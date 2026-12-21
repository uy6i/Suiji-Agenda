// Adapted from mhss1/MyBrain CalendarRepositoryImpl and CalendarEvent (GPL-3.0).
// 2026-12-21: standalone provider, writable calendars, duplicate guard and batched alerts.
package cn.suiji.agenda
import android.content.*
import android.provider.CalendarContract
import android.provider.CalendarContract.*
import java.util.TimeZone

data class CalendarEvent(val title:String,val description:String,val start:Long,val end:Long,val location:String,val calendarId:Long,val minutes:Int)
class CalendarRepositoryImpl(val context:Context){
    companion object {private val writes=Any()}
    fun getCalendars():List<Pair<Long,String>>{
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_COLOR
        )
        val uri = CalendarContract.Calendars.CONTENT_URI
        val contentResolver = context.contentResolver
        val cur = contentResolver.query(uri, projection,
            "visible=1 AND calendar_access_level>=?",arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),null)
        val calendars = mutableListOf<Pair<Long,String>>()
        cur?.use {
            while (cur.moveToNext()) {
                val calID = cur.getLong(0)
                val calendarName = cur.getString(1)
                val accountName = cur.getString(2)
                calendars.add(calID to "$calendarName · $accountName")
            }
        }
        return calendars
    }
    fun addEvent(event:CalendarEvent):Boolean=synchronized(writes){insertOnce(event)}
    private fun insertOnce(event: CalendarEvent):Boolean {
        val resolver=context.contentResolver
        resolver.query(Events.CONTENT_URI,arrayOf(Events._ID),
            "calendar_id=? AND title=? AND dtstart=? AND deleted=0",
            arrayOf(event.calendarId.toString(),event.title,event.start.toString()),null)?.use {
                if(it.moveToFirst()) return false
            } ?: error("无法检查重复日程")
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, event.calendarId)
            put(CalendarContract.Events.TITLE, event.title)
            put(CalendarContract.Events.DESCRIPTION, event.description)
            put(CalendarContract.Events.DTSTART, event.start)
            put(CalendarContract.Events.ALL_DAY, false)
            put(CalendarContract.Events.EVENT_LOCATION, event.location)
            put(CalendarContract.Events.DTEND, event.end)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            put(Events.HAS_ALARM,event.minutes>=0)
        }
        val ops=arrayListOf(ContentProviderOperation.newInsert(Events.CONTENT_URI).withValues(values).build())
        if(event.minutes>=0) ops.add(ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
            .withValueBackReference(Reminders.EVENT_ID,0).withValue(Reminders.MINUTES,event.minutes)
            .withValue(Reminders.METHOD,Reminders.METHOD_ALERT).build())
        check(resolver.applyBatch(CalendarContract.AUTHORITY,ops)[0].uri!=null)
        return true
    }
}
