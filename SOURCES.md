# 随记日程 1.4 开源来源与改动

## 直接使用与改造

- [MyBrain 的 CalendarRepositoryImpl](https://github.com/mhss1/MyBrain/blob/36b27267989aedaaf9826b37215c0520adb8d76a/calendar/data/src/androidMain/kotlin/com/mhss/app/data/CalendarRepositoryImpl.kt) 与 CalendarEvent 是原版日历模块来源。沿用 GPLv3。Calendar.kt 增加重复检查、前后台串行写入和提醒。
- [sherpa-onnx v2.0.4](https://github.com/k2-fsa/sherpa-onnx/tree/v2.0.4) 的 Android 类库和原生库直接进入 APK。采用项目发布的 [中文 Zipformer CTC 模型](https://huggingface.co/csukuangfj/icefall-streaming-zipformer-small-ctc-zh-2025-04-01)。许可见 SHERPA-LICENSE.txt、ORT-LICENSE.txt。LocalVoice.kt 新写了安卓文件解码、声道合并、转写和结果交给日程模型的流程。
- 继续使用 OkHttp、Okio 处理网络请求和飞书长连接，Apache 2.0 许可。

## 查阅后自行实现

- [RikkaHub ClaudeProvider](https://github.com/rikkahub/rikkahub/blob/3e70c0115e761e3a3b8dce763169e7f3c6ae1a46/ai/src/main/java/me/rerere/ai/provider/providers/claude/ClaudeProvider.kt) 以及 [OpenAIProvider](https://github.com/rikkahub/rikkahub/blob/3e70c0115e761e3a3b8dce763169e7f3c6ae1a46/ai/src/main/java/me/rerere/ai/provider/providers/openai/OpenAIProvider.kt)。参考服务商与模型分离、查询模型列表和请求头。没有打包 RikkaHub。Models.kt、Setup.kt、Brain.kt 实现本应用的自动查询、推荐、配置继承和 Claude 消息转换。
- [AppIntroBase](https://github.com/AppIntro/AppIntro/blob/85054d3308960d2975226038837b3b8993193d75/appintro/src/main/java/com/github/appintro/AppIntroBase.kt)。参考按步骤申请权限、跳过和完成交互。未引入 AppIntro 依赖。Direct.kt 用现有原生面板实现引导。
- [飞书官方 CLI 录音转写事件](https://github.com/larksuite/cli/blob/ed1250820a5838b150a94488a8ecde50a0bdf009/events/vc/recording_transcript_generated.go) 和[事件订阅定义](https://github.com/larksuite/cli/blob/ed1250820a5838b150a94488a8ecde50a0bdf009/events/vc/register.go)。参考事件格式、权限和订阅流程。Recording.kt、NoteService.kt、Feishu.kt 新增手机合并片段、加密暂存、去重及长连接处理。未在手机安装或运行电脑 CLI。

## 本版本独立编写的产品逻辑

四秒停输与取消、分享触发、默认日历和自动写入规则、异常项预览、图片与录音分别跟随和覆盖、原有密钥迁移、中文时间核对、控制重复写入、首次开通页面、主模型变更后暂停飞书、测试和构建脚本均为本应用实现。没有找到覆盖全部需求的现成项目。
