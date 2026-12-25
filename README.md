# blbl-tv（blbl-up）

一个面向**电视、盒子、平板、车机**的第三方哔哩哔哩安卓客户端，支持遥控器与触摸操作，兼容 Android 5.0+。

本项目 fork 自 [cat3399/blbl](https://github.com/cat3399/blbl)（基线来自 [MyMaskKing/blbl-up](https://github.com/MyMaskKing/blbl-up)），针对大屏与家庭场景做了较多定制。

- 仓库：<https://github.com/Sunyin0818/blbl-up>
- 下载（CNB，主源）：<https://cnb.cool/sunyin.fun/blbl-tv/-/releases>
- 下载（GitHub，备份）：<https://github.com/Sunyin0818/blbl-up/releases>
- 反馈群：QQ `1059880682`

## 界面预览

| 我的（追番） | 番剧详情 |
| --- | --- |
| ![我的](./screenshots/01-我的.png) | ![番剧详情](./screenshots/04-番剧详情.png) |

| 播放页 | 播放控制层 |
| --- | --- |
| ![播放页](./screenshots/05-播放页.png) | ![播放控制层](./screenshots/06-播放页-控制层.png) |

| 关于应用 | 播放设置（含 PGC 画质） |
| --- | --- |
| ![关于应用](./screenshots/02-关于应用.png) | ![播放设置](./screenshots/03-播放设置.png) |

## 本项目定制

**TV / 遥控器优先**

- 启动后直接进入「我的」页，焦点落在内容区
- 侧边栏只保留「我的」；单页时隐藏顶部标签栏与时钟
- 首页即追番列表，未登录时显示扫码登录入口
- 默认关闭弹幕；默认画质为当前视频可用的最高清晰度（`qn = 0`）
- 设置入口、切换账号需连按两次确认；退出登录保留二次确认

**简洁模式（少儿 / 老人）**

- 移除「我的关注」入口
- 播放页去掉评论 / UP 主页 / 视频详情 / 空降 / 推荐页签
- 详情页去掉三连 / 标签 / 分区 / 推荐
- 用户浮层只保留账号操作
- 自定义快捷键移除可绕过上述限制的动作

**其它**

- 自建更新源（见「更新机制」），自动检查默认开启，按 `versionCode` 比较
- 账号管理并入设置页「账号」分区（切换 / 添加 / 退出）
- 多套主题预设（深夜蓝、暗夜玫瑰、琥珀金、OLED 纯黑、静谧蓝、复古粉、黑金等）、影视/番剧/综艺分类筛选、遥控器自定义快捷键（继承自上游）

## 功能概览

- 导航：我的（追番）/ 搜索 / 分类 / 动态 / 直播 等（按定制裁剪）
- 扫码登录、多账号切换
- 视频播放：Media3 (ExoPlayer) 为默认内核，可选 Ijkplayer
- 播放设置：分辨率 / 编码 / 倍速 / 字幕 / 音轨 / 弹幕
- 弹幕：屏蔽词、透明度、速度、区域、描边等
- 空降助手（SponsorBlock）
- 日志导出、崩溃记录、日志上传
- 应用内检查更新与覆盖安装

## 技术栈

- Kotlin + AndroidX + ViewBinding
- Media3 (ExoPlayer) / [Ijkplayer](https://github.com/cat3399/ijkplayer)
- OkHttp + Protobuf-lite + gRPC
- Material Design 3 + RecyclerView + ViewPager2
- JDK 17，compileSdk 36，minSdk 21

## 构建

环境要求：

- JDK 17
- Android SDK（platform `android-36`、对应 build-tools）
- 在仓库根目录创建 `local.properties`：

```properties
sdk.dir=/path/to/Android/Sdk
```

调试包：

```bash
./gradlew assembleDebug
```

只编译 Java（快速检查）：

```bash
./gradlew compileDebugJavaWithJavac
```

发布包（R8 混淆 + 资源压缩）：

```bash
./gradlew assembleRelease
```

版本号来源：未传 `-PversionName` 时读取根目录 `update.json` 的 `versionName`，`versionCode` 由它推导（如 `1.0.4 → 10004`）。可显式覆盖：

```bash
./gradlew assembleRelease -PversionName=1.0.5 -PversionCode=10005
```

主题检查：`./gradlew app:checkThemeTokens` 会在 `preBuild` 自动执行，布局中禁止硬编码颜色，统一使用 `?attr/` 主题属性。

签名：发布密钥放在 `keystore/release.keystore`（本地，不入库），构建时通过环境变量传入：

```bash
export RELEASE_STORE_PASSWORD=...
export RELEASE_KEY_ALIAS=...
export RELEASE_KEY_PASSWORD=...
```

## 发版

一键发版脚本（构建 → 更新 `update.json` → 推送仓库 → CNB Release → GitHub Release 备份）：

```bash
scripts/release.sh 1.0.5        # versionCode 自动推导
scripts/release.sh 1.0.5 10005  # 手动指定 versionCode
```

依赖：Java 17 / Android SDK、已登录的 `gh`、CNB 令牌（`~/.config/cnb/token`）、上述签名环境变量。

GitHub Actions（手动触发）：

- `android-debug.yml`：输入 `version_name` 构建调试包
- `android-release.yml`：同上，额外需要签名 Secrets
- `android-api19-release.yml`：面向 Android 5 的发布构建

Release Secrets 需要配置：`RELEASE_KEYSTORE_BASE64`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`。

## 更新机制

更新元数据为仓库根目录的 `update.json`，应用内依次尝试：

1. CNB 最新 Release 的 `update.json`（主）
2. GitHub 最新 Release 的 `update.json`
3. jsDelivr / raw GitHub（兜底）

APK 下载默认按 `update.json` 中的 `apk.primary`（当前为 `cnb`），另一源保留兜底。比较版本时优先 `versionCode`，缺失时退回版本名。

## 日志与诊断

- 设置 → 关于应用：导出日志（zip）、上传日志、播放器内核检测
- 崩溃记录保存在应用私有目录，随日志导出打包
- 日志写入异步、限大小；导出/导入使用系统文件选择器，无 DocumentsUI 的设备会给出提示

## 上游与同步

- 基线：`MyMaskKing/blbl-up`（2026-10 后停更）
- 上游：`cat3399/blbl`（唯一仍在维护的根项目）
- 同步方式：按 commit 逐条移植（两侧功能已分叉，无法整枝合并）

已移植的上游修复包括：统一文件选择兼容与无 DocumentsUI 兜底、日志落盘/崩溃存储重构、Web 播放信息 WBI 与字幕 412 修复、搜索刷新回弹、PGC 默认画质、自动播放标题截断测试修正等。

## 支持作者

觉得内容有帮助，请我喝杯咖啡 ☕

| 支付宝 | 微信 |
| --- | --- |
| <img src="./screenshots/tip-alipay.png" width="220" alt="支付宝收款码"> | <img src="./screenshots/tip-wechat.png" width="220" alt="微信收款码"> |

## 反馈

- Issue：<https://github.com/Sunyin0818/blbl-up/issues>
- QQ 群：`1059880682`（进群请注明使用设备）

## 感谢

- [bilibili-API-collect](https://github.com/SocialSisterYi/bilibili-API-collect)：B 站 API 整理
- [BBLL](https://github.com/xiaye13579/BBLL)：页面设计与操作逻辑
- [PiliPlus](https://github.com/bggRGjQaUbCoE/PiliPlus)：部分功能参考
- [debugly/ijkplayer](https://github.com/debugly/ijkplayer)：Ijkplayer 移植
- 上游 [cat3399/blbl](https://github.com/cat3399/blbl)、[MyMaskKing/blbl-up](https://github.com/MyMaskKing/blbl-up)
- 群友们的测试与反馈

## 免责声明与许可

> 不得利用本项目进行任何非法活动，不得干扰 B 站正常运营，不得传播恶意软件或病毒。

1. 禁止在 B 站官方平台及官方账号区域宣传本项目
2. 禁止在微信公众号平台宣传本项目
3. 本项目免费提供，无任何盈利行为

许可证：本仓库目前未附带 `LICENSE`，上游 `cat3399/blbl` 同样未声明许可。二次分发或商用前请先取得作者授权。
