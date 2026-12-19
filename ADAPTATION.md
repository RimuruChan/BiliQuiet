# 适配与测试

模块入口在 [Entry.java](app/src/main/java/dev/biliquiet/module/Entry.java)。只在国区客户端主进程注册拦截器。开关通过 libxposed 远程偏好设置同步，命中次数由后台线程分批写回留白。

## 查找方法

启动时先读取本机缓存。缓存键包含扫描规则版本、手动扫描标记，以及主安装包和拆分包的路径摘要、大小与修改时间。缓存只记录候选类名。加载后仍会检查方法参数、返回类型和接口。

缓存未命中时，先注册名称和签名稳定的方法。对已知的 9.24.0 安装包，还会用文件长度和首尾 DEX 的 CRC 识别内置映射，减少首次启动的等待。这个判断只用于选择兼容规则。

[DexIndex.java](app/src/main/java/dev/biliquiet/module/DexIndex.java) 在后台读取 APK 里的标准 DEX 文件，复用缓冲区，按类型表、接口、方法原型和少量指令特征查找候选。新增的匹配会在当前进程补上。同一个方法不会重复挂接。要求唯一的目标如果出现歧义，会跳过该分支。完整结果写入哔哩哔哩的私有代码缓存。

| 位置 | 主要依据 |
| --- | --- |
| 开屏 | 冷启动选择器和热启动管理器中返回 SplashOrder 的特定静态签名 |
| 暂停 | IAdPausedPageRequestResult 的实现和接收 AdPausedPageData 的构造器，另查找 byte[] 解码函数 |
| 播放器免流推广 | 分别定位 theseus 和 theseus2 的 `showFreeDataGuideToast` 展示协程，按 DEX 类名前缀和协程签名识别变化的数字后缀 |
| 横幅与半屏 | IAdUnderPlayer 的具体实现，按参数和返回类型区分三个横幅入口和半屏面板 |
| 首页与热门 | Pegasus 业务类型、广告字段、回调第一条类型转换指令和热门分页响应 |
| 相关推荐、动态 | Java 和 Kotlin 消息中的广告类型与商业字段 |
| 搜索 | Java 消息的 hasCm，Kotlin 模型的卡片接口、广告类特征字符串与包装类型 |
| 视频提及 | VideoMentions 的游戏分组和非空商业数据。Java 模型还检查无类型分组里的游戏卡，过滤后没有剩余分组时关闭该栏标题 |
| 竖视频 | BRouter 构造器、接收 URI 并返回自身类型的方法、KNTR 路由、StoryEntrance 和视频模式提供者 |

[Hooks.java](app/src/main/java/dev/biliquiet/module/Hooks.java) 负责注册和过滤。Java Protobuf 的列表、计数、按索引读取以及 OrBuilder 访问保持一致。过滤时不改写共享消息。识别广告无需搜索视频标题或 UP 主名字。

自动查找依赖上表的特征。拆分包以外的运行时下载组件、客户端重构或服务端实验可能需要新增规则。设置页的匹配状态无法判断线上是否实际调用了某个入口。

## 复现

已验证的原包为国区 Android arm64 9.24.0（9240300），来自[哔哩哔哩下载中心](https://app.bilibili.com/)。官网会更新安装包，仓库不包含客户端或反编译产物。

- APK SHA-256 为 `640808d91a9b8c51efe9056a984cddba3a67a99e2509dce52eb6b91dc0c1d09d`。
- 签名证书 SHA-256 为 `93ba270f5521139ecafe4bb638ac5b1198bc548f62d9fd8f8580a079faf5910e`。

在 Linux 上设置好 JDK 21、ANDROID_HOME 和构建工具后，按需执行以下测试。

```sh
bash tools/test.sh
bash tools/test-discovery.sh
bash tools/test-art.sh emulator-5554 /absolute/path/to/client.apk
```

1. 本地测试覆盖路由改写、计数去重、开关迁移、缓存读写和失效。
2. 查找测试用 D8 生成两套不同类名的模拟客户端，检查查找结果和多候选处理。
3. ART 测试在独立模拟器上把指定版本的 APK 加入测试进程类路径。脚本使用 adb、curl、unzip 和 sha256sum，结束时清理临时文件。测试使用客户端实际类和构造的消息，模拟 libxposed 回调。它不安装客户端或框架。

发布前还应在装有 LSPosed 的手机上核对冷启动、热启动、暂停和恢复、列表翻页、视频提及、竖视频跳转及返回键。确认开关关闭后原有功能可用，重启后能读到缓存。

验证免流推广时，播放普通视频后从 Wi-Fi 切到移动网络，检查流量提醒和播放确认仍可用。只有客户端准备展示免流推广时才计数。推广受运营商、账号和展示频率影响，单次切网未出现推广不能证明拦截成功。

## 应用内更新测试

在 Actions 手动运行 Update test，下载测试产物并安装到模拟器。包名为 `dev.biliquiet.updatetest`，不注册 LSPosed 模块，使用一次性的调试签名。

测试包里有一份同签名、版本更高的 APK。旧版从内置文件读取模拟的发布信息和安装包，无需连接 GitHub。打开「留白更新测试」，依次检查发现新版、下载进度、安装授权和系统确认。取消安装后应能重试，安装成功后版本号应从 0.0.1 变为目标版本。此流程不使用正式签名，也不会创建 Release。
