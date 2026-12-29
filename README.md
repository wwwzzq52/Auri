<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="116" alt="聆光 Auri 图标" />
</p>

<h1 align="center">聆光 · Auri</h1>

<p align="center">
  <b>通用 Android 蓝牙耳机伴侣 · 开盒 3D 弹窗 · 全局调音 · 个性听感 · 声波清灰 · 护耳守护</b>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%209%20~%2017-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 9~17" />
  <img src="https://img.shields.io/badge/Language-Kotlin%202.2-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.2" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <a href="https://github.com/xxxadministrator-beep/Auri/releases/latest">
    <img src="https://img.shields.io/badge/Latest-v2.1.1-0EA5E9?style=flat-square" alt="Latest v2.1.1" />
  </a>
</p>

<p align="center">
  <a href="https://github.com/xxxadministrator-beep/Auri/releases/latest/download/Auri-v2.1.1-release.apk">
    <img src="https://img.shields.io/badge/%E2%AC%87%EF%B8%8F%20%E7%82%B9%E5%87%BB%E7%9B%B4%E6%8E%A5%E4%B8%8B%E8%BD%BD%E5%AE%89%E5%8D%93%E5%AE%89%E8%A3%85%E5%8C%85-Auri%20v2.1.1%20(2.8MB)-10B981?style=for-the-badge" alt="点击直接下载安卓安装包" />
  </a>
  &nbsp;
  <a href="https://github.com/xxxadministrator-beep/Auri/releases/latest">
    <img src="https://img.shields.io/badge/%F0%9F%93%A6%20%E6%9F%A5%E7%9C%8B%E5%85%A8%E9%83%A8%E7%89%88%E6%9C%AC-Releases-2563EB?style=for-the-badge" alt="查看全部版本 Releases" />
  </a>
</p>

---

**聆光（Auri）** 是一款专为 Android 平台打造的通用蓝牙耳机伴侣应用，采用 **Kotlin + Jetpack Compose** 纯原生构建，全面适配 Android 9 ～ Android 17。

不挑耳机品牌、无需依赖官方 App、无广告、无后台云端追踪——只要是一副标准蓝牙耳机（Classic BR/EDR、BLE 或 LE Audio），打开就能用上媲美系统原生的开盒 3D 弹窗、实时分耳电量、全局多段调音、听力定制、声波清灰排水、护耳提醒与精美佩戴数据统计。

---

## 📥 下载与安装（普通用户 30 秒搞定）

> 不懂代码也没关系，**不需要下载源码**，直接按下面三步下载安装包即可在手机上使用！

### 第 1 步：下载安装包（二选一）
- **最省事（点一下直接下）**：👉 [**点击这里直接下载 Auri v2.1.1 安装包（约 2.8 MB）**](https://github.com/xxxadministrator-beep/Auri/releases/latest/download/Auri-v2.1.1-release.apk)
- **或手动找版本页**：
  1. 点击本页面右侧（手机浏览器往下滑）的 [**Releases**](https://github.com/xxxadministrator-beep/Auri/releases/latest)；
  2. 展开下方的 **Assets** 列表；
  3. 点击后缀为 **`.apk`** 的文件（如 `Auri-v2.1.1-release.apk`）开始下载。

### 第 2 步：安装到手机
1. 下载完成后，在浏览器下载记录或手机「文件管理 → 下载」中找到 `Auri-v2.1.1-release.apk`，点击安装；
2. 如果手机提示 **「允许安装来自此来源的应用」** 或 **「未经应用商店检测」**，请放心选择 **「允许 / 继续安装」**——聆光是完全开源免费的个人作品，未上架商业应用商店，因此系统会有常规提示，全部源码均公开在本仓库可查。

### 第 3 步：首次打开的 3 个小设置（约 10 秒）
1. **允许「附近设备（蓝牙）」**：用来读取耳机连接状态与分耳电量；
2. **开启「悬浮窗权限」**：让耳机开盖/开机时，直接能在手机桌面弹出 3D 电量卡片；
3. **（可选）点击首页左上角天气授予「定位权限」**：用于显示你当前位置的精准天气，以及在查找耳机时记录最后佩戴地图位置；
4. **（可选，强烈推荐）开启「后台无限制」**：在软件右上角设置中一键直达系统电池设置并设为「允许后台运行 / 无限制」，避免手机锁屏后后台被杀导致开盖不弹窗。

### ❓ 下载安装常见问题
- **支持什么手机和耳机？** 支持 **Android 9 ～ Android 17** 手机，**不限品牌**，任意标准蓝牙耳机均可使用（暂不支持 iPhone）。
- **提示「网络慢 / 打不开下载链接」怎么办？** GitHub 服务器在海外，若手机微信/QQ 内置浏览器无法下载，请点右上角 **「在系统浏览器中打开」** 重试，或切换移动数据 / Wi-Fi 后再下。
- **以后出新版本怎么更新？** 直接下载最新版本的 `Auri-vX.X.X-release.apk` 覆盖安装即可，你之前的佩戴统计记录和自定义壁纸会自动保留。

---

## 核心亮点

### 1. 开盒 3D 立体弹窗 & 8 秒动态视频壁纸
- **全品牌免进软件后台弹窗**：内置「系统级 `CompanionDeviceService` 零杀唤醒 + 静态广播冷启守护 + 划卡保活 + 品牌直达自启动引导（小米 / OPPO / 真我 / 一加 / vivo / 华为 / 荣耀 / 三星）+ 严格 ROM 顶部横幅兜底」五层引擎，单次连接只弹一次，不重复打扰。
- **真 3D 立体旋转模型**：内置实时光照与三维网格渲染器，根据耳机形态自动匹配头戴式、入耳式或充电盒模型，支持平滑自转与手指拖动旋转。
- **自定义图片 & ≤8 秒视频壁纸**：支持相册选图或选视频作为弹窗背景，视频自动无损截取前 8 秒并静音居中裁剪循环播放，自适应弹窗卡片尺寸不拉伸。

### 2. 五重协议精准读电量 & 硬件降噪切换
- **多协议电量采集**：聚合标准 BLE GATT Battery Service (`0x180F`/`0x2A19`)、BLE 广播报文解析、HFP 厂商指令（`+IPHONEACCEV` / `+XEVENT`）、Android Metadata 分耳字段与系统广播，尽可能读取左耳 / 右耳 / 充电盒电量，填补部分手机原生状态栏不显示耳机电量的空白。
- **降噪 / 通透快捷开关**：针对支持标准或公开协议的降噪耳机（如 Apple AAP、Sony MDR、Samsung SPP、Soundcore 等），在首页自动呈现「降噪 / 通透 / 关闭」一键切换。

### 3. 全链路专业音质引擎（对所有音乐 App 全局生效）
- **全局多段均衡器**：基于 Android `DynamicsProcessing` 引擎，自动动态绑定网易云音乐、QQ 音乐、B 站等播放器的 `audioSessionId`，支持 5 段直观调节（`60Hz / 250Hz / 1kHz / 4kHz / 12kHz`）与 6 种预设（默认 / 流行 / 摇滚 / 人声 / 低音增强 / 自定义），底层通过 RBJ 滤波公式拟合为 64 段高精度曲线，并配合纯数字前置衰减与 `-0.5 dB` 限幅器防止破音削波。
- **个性听感与声道平衡**：内置全量程无音量限制的 6 频段左右耳独立纯音测听（48kHz 汉宁窗防爆音、切屏/锁屏自动静音防炸耳），测完后生成左右耳独立补偿曲线并叠加进全局均衡器；同步提供左右声道平衡滑块与系统无障碍单声道冲突检测。
- **全局空间音效**：优先协同系统原生 `Spatializer` 空间音频与头部追踪，自动避让防止重复渲染；普通耳机则提供全局「影院氛围 / 音乐厅声场」声学优化模式。

### 4. 护耳保护与健康管理
- **安全音量硬上限**：支持设定蓝牙最大安全音量百分比，耳机连接瞬间多阶段压低突发过高音量（防止连接提示音或上次外放音量炸耳），佩戴期间超过上限自动平滑回弹。
- **自定义久戴提醒**：内置 30 分钟、60 分钟快捷档，也支持任意秒 / 分钟 / 小时自定义阈值；连续佩戴超时后触发轻柔震动、系统通知与顶部悬浮提醒卡片，摘下耳机休息 3 分钟以上自动清零。

### 5. 实用耳机工具箱（真·单耳独立发声）
- **查找耳机（全中国主流地图适配）**：内置地图自动完成 WGS-84 → GCJ-02 精准纠偏（海外自动切换 OpenStreetMap），支持一键唤起 **高德地图 / 百度地图（BD-09） / 腾讯地图 / 华为花瓣地图** 及其他任意支持 `geo:` 协议的地图应用；近场寻物支持 **左耳 / 右耳 / 双耳** 渐进式高频蜂鸣（仅耳机发声不吵手机外放）。
- **高频声波清灰 / 排水**：内置 165Hz 低频振动排水与高频扫频清灰模式，支持双耳、仅左耳、仅右耳独立清理。
- **低延迟零串扰直通**：针对部分 Android 机型默认通道挂载系统空间音效导致左右耳串音的问题，寻物、清灰与测听全面直连原生 48kHz 低延迟零音效通道，实现真正的单耳独立播放。

### 6. Apple iOS 26 液态玻璃美学、四套交互光效画廊 & 日历日程提醒
- **真·AGSL 光学折射液态玻璃**：底部极简纯图标悬浮胶囊（左设备 · 中今天 · 右统计）在 Android 13～17 上启用 **AGSL `RuntimeShader` 曲面折射透镜 + GPU 高斯模糊**，支持按压下沉与松手静音弹性回弹。
- **设备页 4 套明暗双适配光效画廊**：内置 **水波（默认，澄澈声学涟漪） / 棱镜（液态光学折光） / 星轨（精密声学日晷） / 极光（重构丝绸星云）** 四种实时互动光效，明亮主题温润通透、深色主题深邃立体，一键切换即时预览。
- **统计页接入系统日历与待办提醒**：支持授权读取手机系统日历未来 7 天日程、一键为日历事件开启提前提醒、新建待办提醒并可选同步写入系统日历；到点触发通知 + 轻柔震动 + 悬浮玻璃提醒卡片。
- **全周期数据可视化**：本地 SQLite 离线记录日 / 周 / 月 / 累计佩戴数据（跨小时会话精准拆分），首页配备实时 GPS 天气栏与「今日佩戴时段」柱形 + 折线组合图，统计页配备「本周佩戴时长」交互式双色平滑贝塞尔折线图。

---

## 技术栈与项目结构

- **语言与框架**：Kotlin 2.2 + Jetpack Compose（Material 3）+ Coroutines / StateFlow
- **目标版本**：`compileSdk = 37`（Android 17），`targetSdk = 37`，`minSdk = 28`（Android 9+）
- **核心模块**：
  ```text
  app/src/main/java/com/example/calmbuds/
  ├── MainActivity.kt              # 应用入口、动态权限与沉浸式系统栏
  ├── audio/                       # 64段RBJ均衡器、听力测听引擎、声波清灰、寻物音频、安全音量守护、空间音效
  ├── bluetooth/                   # 蓝牙状态监控、五重电量采集、BLE广播解析、硬件ANC控制、伴侣唤醒、设备配对
  ├── data/                        # SQLite 本地佩戴数据库、统计仓库、天气获取、耳机定位记录
  ├── model/                       # 耳机、均衡器、听感、统计与设备管理数据模型
  ├── service/                     # 桌面 3D 弹窗管理、前台守护服务、久戴提醒、自定义壁纸管理
  └── ui/                          # 今天/统计/设备主界面、实时毛玻璃组件、3D耳机渲染器、物理回弹抽屉与主题系统
  ```

---

## 开发者本地编译运行（普通用户请看上方「下载与安装」）

1. 安装 **Android Studio**（建议配置 **JDK 17** 作为 Gradle JDK，并安装 **Android SDK 37 / build-tools 36.0.0**）。
2. 克隆本仓库并打开项目目录：
   ```bash
   git clone https://github.com/xxxadministrator-beep/Auri.git
   ```
3. 执行构建命令：
   ```bash
   ./gradlew :app:assembleDebug
   ```
4. 如需发布签名版 APK，可在项目根目录 `keystore/` 放入签名文件，并同时设置环境变量 `CALMBUDS_STORE_PASS`、`CALMBUDS_KEY_PASS`（可选 `CALMBUDS_KEY_ALIAS`，默认 `calmbuds`）后运行 `./gradlew :app:assembleRelease`。

---

## 权限与隐私说明

聆光（Auri）**无广告、无后台行为追踪、无录音/麦克风权限**。所有蓝牙记录、听感曲线、提醒与佩戴数据均仅保存在你的手机本地：

- **附近设备（蓝牙）**：读取耳机连接状态、分耳电量与快捷配对。
- **悬浮窗权限**：在手机桌面和其他 App 上方展示开盒 3D 弹窗、久戴及日程提醒卡片。
- **位置权限（可选）**：用于首页显示当地天气、记录耳机最后一次断开位置。
- **日历权限（可选）**：在统计页读取手机系统日历日程，并支持将新建提醒同步写入系统日历。
- **通知权限（可选）**：用于久戴护耳提醒、日程到点提醒及前台保活状态栏展示。
- **联网域名透明度**：仅在首页刷新天气（`api.open-meteo.com`；未授定位时通过 `get.geojs.io` / `ipwho.is` 获取城市级近似位置）与查找耳机加载地图瓦片（`webrd0*.is.autonavi.com` / `tile.openstreetmap.org`）时发起只读请求。

---

## 开源许可

本项目基于 [MIT License](LICENSE) 开源。
