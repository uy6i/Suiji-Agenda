package cn.suiji.agenda

import android.content.Context
import android.net.Uri
import android.media.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import com.k2fsa.sherpa.onnx.*

fun monoPcm(data:ByteBuffer,channels:Int,floating:Boolean):FloatArray{
    require(channels in 1..8)
    data.order(ByteOrder.LITTLE_ENDIAN)
    return FloatArray(data.remaining()/channels/(if(floating)4 else 2)){
        var sum=0f
        repeat(channels){sum+=if(floating)data.float else data.short/32768f}
        sum/channels
    }
}
@Synchronized fun localVoice(ctx:Context,uri:Uri):String{
    val extractor=MediaExtractor()
    try{
        extractor.setDataSource(ctx,uri,null)
        val index=(0 until extractor.trackCount).firstOrNull{extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}?:fail("找不到音轨，请选录音文件")
        val format=extractor.getTrackFormat(index)
        if(format.containsKey(MediaFormat.KEY_DURATION)&&format.getLong(MediaFormat.KEY_DURATION)>300000000L)fail("请先裁剪至 5 分钟以内")
        extractor.selectTrack(index)
        val config=OnlineRecognizerConfig(modelConfig=OnlineModelConfig(
            zipformer2Ctc=OnlineZipformer2CtcModelConfig(model="voice/model.int8.onnx"),
            tokens="voice/tokens.txt",numThreads=2))
        val recognizer=OnlineRecognizer(ctx.assets,config)
        try{
            val stream=recognizer.createStream()
            try{
                val result=StringBuilder()
                var sampleRate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var seconds=0.0
                fun feed(data:FloatArray,rate:Int){
                    if(data.isEmpty())return
                    require(rate in 8000..192000)
                    seconds+=data.size.toDouble()/rate
                    if(seconds>301.5)fail("录音超过 5 分钟")
                    sampleRate=rate
                    stream.acceptWaveform(data,rate)
                    while(recognizer.isReady(stream)){
                        recognizer.decode(stream)
                        if(recognizer.isEndpoint(stream)){
                            val line=recognizer.getResult(stream).text.trim()
                            if(line.isNotEmpty())result.appendLine(line)
                            recognizer.reset(stream)
                        }
                    }
                }
                decodeAudio(extractor,format,::feed)
                feed(FloatArray(sampleRate),sampleRate)
                stream.inputFinished()
                while(recognizer.isReady(stream))recognizer.decode(stream)
                result.append(recognizer.getResult(stream).text)
                return result.toString().trim().ifBlank{fail("未听清中文语音，请检查录音或改用云端转写")}
            }finally{stream.release()}
        }finally{recognizer.release()}
    }catch(e:LinkageError){fail("本机语音引擎不可用，请改用云端转写")}
    finally{extractor.release()}
}
private fun decodeAudio(ex:MediaExtractor,f:MediaFormat,feed:(FloatArray,Int)->Unit){
    val mime=f.getString(MediaFormat.KEY_MIME)!!
    fun deliver(buf:ByteBuffer,format:MediaFormat){
        val encoding=if(format.containsKey(MediaFormat.KEY_PCM_ENCODING))format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
        if(encoding!=AudioFormat.ENCODING_PCM_16BIT&&encoding!=AudioFormat.ENCODING_PCM_FLOAT)fail("请选择 16 位 WAV 或普通录音")
        feed(monoPcm(buf,format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),encoding==AudioFormat.ENCODING_PCM_FLOAT),format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
    }
    if(mime=="audio/raw"){
        val buf=ByteBuffer.allocateDirect(1024*1024)
        while(true){
            buf.clear()
            val n=ex.readSampleData(buf,0)
            if(n<0)break
            buf.position(0);buf.limit(n);deliver(buf,f)
            if(!ex.advance())break
        }
        return
    }
    val codec=MediaCodec.createDecoderByType(mime)
    try{
        codec.configure(f,null,null,0);codec.start()
        val info=MediaCodec.BufferInfo()
        var ended=false
        var stalled=0
        while(true){
            if(!ended){
                val i=codec.dequeueInputBuffer(10000)
                if(i>=0){
                    val n=ex.readSampleData(codec.getInputBuffer(i)!!,0)
                    if(n<0){codec.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);ended=true}
                    else{codec.queueInputBuffer(i,0,n,ex.sampleTime,0);ex.advance()}
                }
            }
            val index=codec.dequeueOutputBuffer(info,10000)
            if(index>=0){
                stalled=0
                if(info.size>0)deliver(codec.getOutputBuffer(index)!!,codec.outputFormat)
                codec.releaseOutputBuffer(index,false)
                if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0)break
            }else if(++stalled>1000)fail("无法解码此录音")
        }
    }finally{codec.release()}
}
