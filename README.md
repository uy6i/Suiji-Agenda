# 随记日程 · Suiji Agenda

用文字、截图和中文录音生成 Android 系统日程。支持 Claude、OpenAI 兼容接口、手机本地中文转写和可选的飞书纪要同步。

**1.4 试用版** · Android 9 及以上 · ARM64 · [GPL-3.0](LICENSE) · [开源来源](SOURCES.md)

[从源码构建](#源码与构建) · [首次配置](#第一次使用) · [飞书同步](#飞书触发范围)

构建后将 dist/Suiji-1.4.apk 复制到手机安装。自行构建时请保管好签名文件，只有相同签名的 APK 才能覆盖安装。仅含 arm64-v8a 本地语音引擎。安装包大小约 32 MB。

## 第一次使用

1. 在「欢迎使用随记日程」点「连接日程模型」。选服务商，填 API Key。Claude 官方密钥通常可按前缀识别。通用 sk- 密钥可能属于多个平台，先选厂商，避免密钥被发错。应用只访问所选接口。内置服务商输入密钥后会自动查询模型。自定义兼容地址请手动点「获取可用模型」。模型列表仅说明该服务商返回了这些 ID，不保证额度、地区或多模态能力。查不到时可直接填模型 ID。点保存。
2. 选择个人日历并允许日历读写。确认服务商和日历后点「开启自动写入」。如果点了「稍后设置」，从右上角设置 → 开通指引与自动写入重新进入。只想保留手动模式，可以关闭自动写入。
3. 飞书是可选项。建议先完成前两步，再点首页「飞书纪要」。若以前已连接，普通纪要仍可使用。要新增录音豆转写，先暂停同步，再勾选同时申请飞书录音转写权限，重新授权，返回点完成并在同步设置开启。更换主接口或主模型会暂停运行中的飞书同步，请确认新服务商后重新启动。

## 直接写入

- 在首页输入或粘贴，保持页面在前台，停输 4 秒自动处理。点击提示可取消。长文字建议先在其他应用编辑好再粘贴，避免停顿时提前提交。也可以通过系统分享文字、图片或单个音频文件。选好图片或录音后会自动处理该文件，无需点上传、识别或保存。手动新增按钮继续提供手动录入。
- 模型返回的未来时间明确且通过校验的事项写入所选日历。结束时间默认加 30 分钟，默认提前 15 分钟提醒。过去时间、缺时间、标记不确定或写入失败的项目会进入预览。普通输入的预览不是永久草稿。日历内同一标题、开始时间、日历编号的事项会跳过。模型可能识别错误，请核对重要事项。自动处理触发后即使点取消，也不能撤回已发送的请求或已写入的日程。
- 自动模式会把输入和转写结果发给日程模型，图片发给图片模型，云端录音发给转写接口，可能收费。请只提交有权处理的内容。录音文件使用「本机中文转写」时音频留在手机，转写结果仍会用于云端日程提取。系统日历可能同步至所选账户。
- 设置 → 图片与录音，分别修改图片和录音服务商、模型、密钥。默认动态跟随主配置，独立设置后可点「恢复跟随日程配置」。旧版单独配置的媒体密钥会保留，若需要统一请恢复跟随。清除主密钥不会清除独立配置。
- Claude 默认文字和图片走官方 Messages 接口，录音走本机中文转写。通义千问北京区默认使用视觉模型和 qwen3-asr-flash。OpenAI 默认使用转写接口。其他服务商若只有文字能力，请为图片另选视觉模型。录音建议选 5 分钟以内的中文 MP3、M4A 或 WAV。云端一般限制 9 MB。语音气泡需先导出为可访问的普通音频。

## 飞书触发范围

手机与飞书直接长连接。按飞书授权页面创建独立个人应用或使用自己管理的自建应用，完成只读授权，再选姓名、私人日历，允许通知，保留「自动写入明确指派给我的日程」勾选并启动。授权与启动需要在本机操作，飞书端如果限制创建应用、设备登录或事件订阅，需在平台解决。

- 普通会议走智能纪要生成事件 vc.note.generated_v1。应用需要 vc:note:read、docx:document:readonly、search:docs:read、offline_access。手动补收的历史文档仅进入待确认。
- 录音豆另需 vc:recording:read 和 vc.recording.recording_transcript_generated_v1。收到转写片段后合并处理，若收到 vc.recording.recording_ended_v1 则等待 4 秒收尾，否则在最后一批转写后 60 秒处理。这是事件触发的延迟任务，没有定时扫描文档。此能力仅适用于飞书投递的 recording_bean 转写事件，不能监听普通语音气泡或本地录音开始。
- 飞书正文和姓名会发给主模型。自动写入要求原文中有匹配姓名、明确归属和可核实的未来日期与时刻。缺失信息在飞书待确认里查看，模型识别为其他人的事项跳过。飞书自动事件每次最多自动写 10 条。录音豆相对日期以手机接收该批录音的日期为参考，若延迟跨天可能发生偏差。
- 长连接不保证永久在线。断网、强制停止和系统休眠可能造成遗漏，手机重启后请打开应用。若显示订阅失败请检查开放平台事件、权限与应用发布状态，暂停后重启同步。普通纪要可手动补收。若应用要求 DPoP 绑定，当前版本无法完成该应用的授权。

## 验证范围

已编译、检查签名及打包对齐。用本地样例验证模型选择、Claude 请求、密钥继承、日历判断、录音事件及音频采样。Windows 上使用同款开源模型跑通两段 16 kHz 及一段 8 kHz 样例。没有用用户的模型密钥发起付费测试，没有在 Android 实机验证系统权限、录音解码、飞书实际推送或系统日历提醒。开源来源及改动请看 SOURCES.md。

## 源码与构建

基于 https://github.com/mhss1/MyBrain 提交 36b27267989aedaaf9826b37215c0520adb8d76a，版权归 MyBrain 原作者和贡献者所有。2026-12-21 修改 CalendarRepositoryImpl.kt 与 CalendarEvent.kt 合入 Calendar.kt，简化依赖、筛选可写日历、增加判重和批量操作写入提醒。中文 UI、模型请求和配置独立实现。整体按 GPL-3.0 许可，详见 LICENSE。无原项目官方关联。

Windows 11 PowerShell 7.4+，源码文件夹的上级目录创建 .k90build，按下列子路径解压：
- jdk/任意子目录/bin/java.exe（JDK 17）
- kt/kotlinc（Kotlin 2.1.21）
- sdk/android-35/android.jar（Android platform 35 r02）
- tools/android-15/aapt2.exe（Android Build Tools 35.0.0 Windows）

在源码文件夹运行 ./build.ps1 生成 dist/Suiji-1.4.apk。首次构建会生成本地签名文件 .k90build/suiji-public.p12 与 suiji-public-sign.txt，妥善保管，勿分享。更换签名无法覆盖安装。
另需将 https://dl.google.com/dl/android/maven2/com/android/tools/r8/8.7.18/r8-8.7.18.jar 保存为 .k90build/r8.jar 后运行脚本。



1.4 还需在构建前将下列文件放入 .k90build 目录。测试用 JSON 库不进入 APK。

| 文件 | 来源 |
|---|---|
| okhttp4.jar | https://repo.maven.apache.org/maven2/com/squareup/okhttp3/okhttp/4.12.0/okhttp-4.12.0.jar |
| okio3.jar | https://repo.maven.apache.org/maven2/com/squareup/okio/okio-jvm/3.6.0/okio-jvm-3.6.0.jar |
| json-test.jar | https://repo.maven.apache.org/maven2/org/json/json/20250517/json-20250517.jar |

OkHttp 和 Okio 采用 Apache 2.0，版权归 Square 等贡献者，见 Apache-2.0.txt。飞书协议实现参考官方 MIT 开源项目 [Lark CLI](https://github.com/larksuite/cli/tree/ed1250820a5838b150a94488a8ecde50a0bdf009) 和 [Go SDK](https://github.com/larksuite/oapi-sdk-go/tree/e3861dc9810f9c7d766a1ec7d749caf8264c8fd1)，许可见 Lark-CLI-MIT.txt 和 Lark-Go-MIT.txt。1.2 新增文件为 Feishu.kt、Wire.kt、Notes.kt、NoteService.kt 和 SyncUi.kt，并调整主界面、清单和测试。构建时 Check.kt 独立执行。没有内置真实账号、应用密钥或模型凭证。


1.4 还需在 .k90build 下创建 voice14 目录。将 [sherpa-onnx-2.0.4.aar](https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar) 作为 ZIP 解压到 voice14 根目录，将 [中文模型压缩包](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01.tar.bz2) 连同内部顶层目录解压到 voice14。脚本只打包 arm64-v8a 的 JNI 和 ONNX Runtime 及模型、词典。示例音频和测试代码不进入安装包。

- AAR SHA-256 1A0408DD0B315E20C2F7A340476C56E5581E923F44E0DC38E9F7750640905EFC
- 模型压缩包 SHA-256 B3B309F7CE4A737195FCC6963EA19B0653A7D3401580AF5AE0D3E284CBB71F0B

## 安全与反馈

请勿在 Issues、截图或日志里粘贴 API 密钥、应用密钥、令牌、真实纪要和个人日历内容。反馈问题时请附 Android 版本、应用版本、操作步骤和脱敏后的错误提示。
