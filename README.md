# 听歌成谱 · AI 听歌成谱（Android / 全离线）

一个把音频**在手机本地离线转成乐谱**的 Android 应用：导入歌曲（或抓取系统正在播放的音频）→ 可选分轨 → 自动识别音符、节拍、调号 → 生成五线谱 / 简谱 / 吉他 TAB / MusicXML / MIDI / PDF / PNG，并编配成多声部乐队初稿，导出后用 Guitar Pro 7/8 打开继续编辑。

**不联网、不上传音频、不弹下载框**：四套模型权重全部实体内置在 APK 中，装好即可断网使用。

---

## 它到底能做什么

| 能力 | 说明 |
|---|---|
| 音频导入 | mp3 / wav / m4a / flac / ogg / aac，本地解码、重采样、声道下混，统一预处理 |
| 系统内录 | `MediaProjection` + `AudioPlaybackCapture` 抓取其他 App 播放流；拒绝或无权限时给出明确原因并回退到文件导入 |
| 四种分轨模式（全内置、一次只挂一条链） | ① 直接扒谱（Basic Pitch）<br>② Spleeter 2stems：人声 / 伴奏<br>③ HTDemucs 4stems：drums / bass / other / vocals<br>④ htdemucs_6s 6 源：drums / bass / other / vocals / guitar / piano |
| 分轨后处理 | 可转谱轨逐轨喂 Basic Pitch 出音符；鼓轨走 onset + 频段分类出节奏型；人声轨只做段落与进入点分析（**不转成器乐 MIDI**） |
| 乐理分析 | BPM 估计、拍号、音级直方图判调号，不写死 120 BPM / 4/4 / C 大调 |
| 编辑与演奏 | 五线谱 / 简谱 / TAB 渲染（本地 VexFlow assets）、播放与变速、按五度圈移调（一次同时改音高 / 调号 / MIDI 与播放）、撤销 / 重做、动态弦品重算 |
| 编配初稿 | 规则引擎按难度三档生成五声部（主音吉他 / 节奏吉他 / 贝斯 / 键盘 / 鼓）编配草稿，标「初稿·待人工微调」 |
| 导出 | 多声部 MusicXML + MIDI + TAB、PDF / PNG 图片；导出 → 用 Guitar Pro 打开继续改（**不直出 `.gp`**） |
| 本地曲库 | 内置 4 首真实 MusicXML 示例（欢乐颂 / 小星星 / 致爱丽丝 / 卡农） |

## 使用方法（装上 App 后怎么用）

1. **安装**：从 Releases 下载 APK（约 509 MB）传到 Android 7.0+ 手机安装；系统会提示「允许安装未知来源应用」，允许即可。首次启动会把 ONNX 权重一次性解包到应用私有目录（这是本地初始化，**不是联网下载**），完成后可以彻底断网使用。
2. **扒谱**：进入「扒谱」页 → 选择音频文件（mp3 / wav / m4a / flac / ogg / aac），或点「申请内录」抓取其他 App 正在播放的音乐 → 选分轨模式：直接扒谱 / 人声伴奏 2 轨 / 四轨分离 / 六轨分离 → 点识别，等进度条完成。
3. **看谱与播放**：自动跳到「谱面」页，查看五线谱 / 简谱 / 吉他 TAB，可播放、变速；点「移调」在五度圈列表里选目标调，点「应用」后音符音高、调号、MIDI 与播放同步平移，弹窗里也会标出「原调」。
4. **编辑与导出**：在「编辑」页微调音符；在「谱面」页导出 MusicXML / MIDI / TAB / PDF / PNG。要把产物变成 Guitar Pro 文件：把导出的 MusicXML 或 MIDI 传到装有 Guitar Pro 7/8 的电脑，用「文件 → 导入」打开后继续改指法与排版（App 只出初稿，**不直出 `.gp`**）。
5. **曲库**：「我的」页内置欢乐颂 / 小星星 / 致爱丽丝 / 卡农四首示例谱，点开即可试听、移调、导出，适合先验证功能。

使用提示：3–4 分钟的歌做 4 轨 / 6 轨分轨要几十秒到几分钟，机身发热属正常；一次只跑一条分轨链，跑完一条再跑下一条；六轨分离是实验性功能，吉他源质量勉强、钢琴源有串音；空谱时导出按钮会禁用并给提示。

## 使用方向（适合谁、用在哪）

| 人群 / 场景 | 怎么用 |
|---|---|
| **吉他 / 乐队玩家** | 把喜欢的歌扒成 TAB 与五声部初稿（主音吉他 / 节奏吉他 / 贝斯 / 键盘 / 鼓），导出 MusicXML / MIDI 导入 Guitar Pro 继续编配、排指法、练琴 |
| **翻唱 / 编曲爱好者** | 用 4 轨 / 6 轨分离出人声、伴奏、鼓、贝斯、吉他、钢琴各轨，做扒带参考；人声轨自动只做段落与进入点分析 |
| **音乐老师 / 学生** | 快速得到一首歌的参考谱与 BPM / 调号；用移调功能把歌转到自己乐器顺手的调 |
| **注重隐私的用户** | 全程离线本地推理，音频不离开手机；断网也能完整使用 |
| **练耳 / 学习** | 内置四首示例谱直接对照播放听音，观察音符、调号与鼓节奏型的对应关系 |

明确不适合的场景：直接产出可出版级乐谱（产物定位是「初稿·待人工微调」）；需要 iOS 的用户（本应用仅 Android）；对分轨速度有秒级要求的用户（端侧大模型推理以分钟计）。另外，扒谱对象的版权归属原权利人，请自行遵守版权法规、仅用于个人学习。

## 技术栈与流水线

```
音频输入 → 统一预处理（解码 / 48000→44100→22050 重采样 / 下混或伪立体声 / 切窗 OLA / 空值守卫）
        → 分轨（用户四选一，互斥串行，跑完即释放 Interpreter / OrtSession）
        → 可转谱轨 Basic Pitch（22050Hz 单声道，2s/43844 窗，[contour, note, onset]）
        → 音符事件 + 鼓节奏型 + 段落结构
        → BPM / 拍号 / 调号估计 + 规则引擎五声部编配 + TAB DP 弦品重算
        → 多声部 MusicXML / MIDI / TAB / PDF / PNG
```

- **UI**：Kotlin + Jetpack Compose + Material 3，四页壳（扒谱 / 谱面 / 编辑 / 我的）
- **谱面渲染**：WebView + 本地 `assets/vexflow-min.js`，零 CDN
- **推理运行时**：TensorFlow Lite / LiteRT（Basic Pitch、HTDemucs 4stems GPU delegate 优先）、ONNX Runtime Android（Spleeter、htdemucs_6s）
- **大权重读取**：`AssetFileDescriptor + FileChannel.map()` 的 `MappedByteBuffer`，避免 245MB 全量读进 `byte[]`；`.tflite` / `.onnx` 在 `build.gradle.kts` 配 `noCompress` 以 STORED 打包
- **ONNX 安装后解包**：首次启动把 assets 里的 ONNX 复制到 `filesDir/models/`，校验 SHA-256 一致则跳过；这是本地初始化，不是下载
- **最低要求**：Android 7.0（minSdk 24），targetSdk 34；APK 约 509 MB，连同解包副本安装后约 1 GB

## 模型来源与许可

| 模型 | 来源 | 许可 |
|---|---|---|
| Basic Pitch (Spotify, ICASSP 2022) | `github.com/spotify/basic-pitch` | Apache-2.0 |
| Spleeter 2stems (Deezer) ONNX fp16 转换版 | `csukuangfj/sherpa-onnx-spleeter-2stems-fp16` | MIT |
| HTDemucs 4stems (Meta, arXiv:2211.08553) TFLite 转换版 | `facebookresearch/demucs` / `soniqo/HTDemucs-Android` | MIT |
| htdemucs_6s (Demucs v4 实验性 6 源) ONNX fp16 | AudioWeb / StemSplitio 现成导出 | MIT |

本仓库只包含**自研源码与文档**；上述权重为第三方模型转换产物，请按各自许可使用。仓库未附源码 LICENSE，如需开源许可请仓库所有者补充。

## 构建（还原全内置 APK）

需要 JDK 17、Gradle 8.9、Android SDK 34（build-tools 34.0.0）以及下列**五套真实权重**放在 `android/app/src/main/assets/` 下：

| 路径 | 字节数 | SHA-256 |
|---|---:|---|
| `basic_pitch.tflite`（已随仓库提供） | 204,448 | `3db297d54af8e01c6e5618245c956b1d71b6a2b978cb2dedb527173186552676` |
| `models/vocals.fp16.onnx` | 19,681,017 | `24cef84aedcd1fe87c0b743ef3370ad34dc1fabf6c9014d6128a75a538c7b668` |
| `models/accompaniment.fp16.onnx` | 19,681,024 | `d14cea55793cc531a5875f5f4da08207d1c5ab9292e8e0099a104eecb014fcc0` |
| `models/separator-fused-norm.tflite` | 244,796,736 | `3b4aeed464fc0ce5cde49a3404d1cb47ff64a33bc51e88f6de98eaa0fa45d445` |
| `models/demucs_htdemucs_6s_s78_fp16w_ca.onnx` | 136,428,532 | `7ce55792e2231c93fbf92de95f5fd5b3a5e6c89f7db690dfd693e8f1dce56869` |

四个大权重因超过 GitHub 单文件 100 MB 限制**未入库**，需按上表哈希就位后再构建；构建出的 APK 中 `assets/models/` 必须仍为 STORED（未压缩）。

Windows 中文路径下建议通过 ASCII subst 盘符构建（参考 `tools/build_android.ps1`，其中 JDK/SDK/Gradle 路径需按本机修改）：

```powershell
subst X: "C:\AI听歌成谱"
$env:JAVA_HOME = "C:\AndTools\jdk17"
$env:ANDROID_HOME = "C:\AndTools\sdk"
& "C:\AndTools\gradle-dist\gradle-8.9\bin\gradle.bat" -p X:\android --no-daemon assembleDebug
zipalign -f -p 4 app-debug.apk aligned.apk
apksigner sign --ks <你的keystore> --out signed.apk aligned.apk
```

单元测试：`gradle -p X:\android testDebugUnitTest`（当前 108 个用例全绿）。

## 已知限制（如实记录，非隐瞒）

- **真机验证尚未回填**：本机无真机、无 Android Studio、AVD 因 hypervisor 缺失起不来。TFLite/ORT native `.so` 真机加载、四条分轨链 native 推理、MediaProjection 真抓系统播放流、Guitar Pro 真导入，均标记为「未验·非缺陷」，详见 `交付/真机验收清单.md`。构建侧已验证源码、单测、权重实体与 SHA-256、noCompress STORED、签名 v2/v3。
- **6 源质量口径**：Demucs v4 6 源为官方实验性模型，吉他源质量勉强、钢琴源 bleeding 与伪影较多；「6 轨更全」≠「每轨更干净」，输出自带 rescale 会改变轨间相对音量。
- **互斥串行**：任何时刻只挂一条分轨链，4 源 TFLite / 6 源 ONNX / Spleeter 三者互斥，防止 OOM；3–4 分钟歌串行分轨在旗舰机上约几十秒到几分钟，会发热。
- **Guitar Pro 桥接**：导出的是 MusicXML / MIDI / TAB 初稿，导入 GP 7/8 后需自行核对弦品与排版；不直接生成 `.gp` 文件。
- **体积**：全内置 APK 约 509 MB，适合本地侧载；上架 Google Play 需改 Play Asset Delivery（会重新引入按需下载，本阶段不做）。
- **仅 Android**：不提供 iOS 版本。
