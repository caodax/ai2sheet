# 听歌成谱

给想把喜欢的歌扒成谱的吉他手和乐队：导入一首歌，离线出五线谱、简谱和吉他 TAB，导出 MusicXML / MIDI 后能进 Guitar Pro 接着改。

<!-- 截图占位：如需展示，把谱面页截图存为 screenshot.png 放仓库根目录，再取消下一行注释 -->
<!-- ![听歌成谱 谱面页](screenshot.png) -->

## English

**Who it's for** — Guitarists, band players and music students who want a score for a song they like, without waiting on someone else's transcription or buying a tab book.

**Input → output** — Pick an mp3 / wav / m4a / flac and tap recognise: the app estimates BPM, time signature and key, then renders staff notation, numbered notation (jianpu) and guitar TAB, and exports MusicXML / MIDI / PDF / PNG. Optionally split the song into stems first (vocals + accompaniment, four stems, or six) to transcribe each part separately, and generate a five-part band draft (lead guitar / rhythm guitar / bass / keyboard / drums) marked "draft, needs manual polish". Everything runs on the phone and the four models are packed inside the APK, so it works with the network off and the audio never leaves the device.

**Install** — Download the APK (about 509 MB, Android 7.0+) from [Releases](https://github.com/caodax/ai2sheet/releases/latest) and install it. The first launch unpacks the models into the app's private folder — that is local initialisation, not a download.

**Who it fits** — 1) Guitar and band players who want a TAB to practise from; 2) Cover and arrangement hobbyists splitting a track into vocals, drums, bass and guitar; 3) Teachers and students who need a reference score with BPM and key.

## 中文说明

**给谁用** —— 想把喜欢的歌扒成谱的吉他手、乐队玩家和音乐学生。省掉等别人扒谱、或花钱买 TAB 的环节。

**输入 → 输出** —— 选一首 mp3 / wav / m4a / flac 点识别：自动估 BPM、拍号和调号，出五线谱、简谱和吉他 TAB，可导出 MusicXML / MIDI / PDF / PNG；也可以先把歌拆成人声+伴奏、四轨或六轨，再逐轨转谱，并生成一份五声部乐队编配草稿（主音吉他 / 节奏吉他 / 贝斯 / 键盘 / 鼓），标着「初稿·待人工微调」。想继续改指法与排版，把导出的 MusicXML 或 MIDI 传到电脑，用 Guitar Pro 7/8 打开导入即可。四套模型打包在 APK 里，装上后断网也能用，音频不离开手机。

**安装** —— 从 [Releases](https://github.com/caodax/ai2sheet/releases/latest) 下载 APK（约 509 MB，Android 7.0 及以上）传到手机安装。首次启动会把模型解包到应用私有目录，这是本地初始化，不是联网下载。

**适合这几类人** —— ① 想拿 TAB 练琴的吉他手与乐队；② 做翻唱、编曲，想把歌拆成人声、鼓、贝斯、吉他各轨的人；③ 需要参考谱和调号的音乐老师与学生。

**几句实话** —— 3～4 分钟的歌做四轨或六轨分离要几十秒到几分钟，机身发热属正常，同一时刻只跑一条分离链；六轨分离是实验性功能，吉他轨质量勉强、钢琴轨有串音。产物定位是初稿，不是出版级乐谱；App 只出 MusicXML / MIDI，不直接生成 `.gp` 文件。仅支持 Android。扒谱对象的版权归原权利人，请仅用于个人学习。

**构建** —— 需要 JDK 17、Gradle 8.9、Android SDK 34，四个大模型权重超过 GitHub 单文件限制未入库，需按哈希就位后再构建（详见仓库内说明）。
