# YSMSync — Paper 26.2+ 移植说明

## 目标与边界

- 编译基线：Paper API `26.2.build.135-stable`。
- 插件描述符最低 API：`26.2`。
- JVM：Java 25。
- 目标运行范围：Paper 26.2 及后续 Paper 26.x；每个目标服务端版本仍需单独进行启动、收发包和模型同步验证。
- 协议通道：`yes_steve_model:2_6_0`。

**服务端兼容与客户端兼容是两件事。** 插件支持 Paper 26.2+，不意味着官方 YSM 客户端支持 Minecraft 26.2+。官方 YSM 文档列出的 2.6.5 NeoForge 版本是 26.1.2；ModernYSM 上游当前 README 列出的客户端构建目标为 26.3（Fabric / NeoForge / Forge）和 26.4-rc-1（Fabric），未列出 26.2。若玩家使用 26.2 或更高版本客户端，必须先确认其实际模组构建支持该游戏版本。

## 主要移植变化

### 1. 移除编译期 NMS 依赖

旧版 `PaperYsmPayloadBridge` 直接导入以下服务端实现类：

- `ServerboundCustomPayloadPacket` / `ClientboundCustomPayloadPacket`
- `CustomPacketPayload` / `DiscardedPayload`
- `Identifier`
- `ServerPlayer` / `Connection` / `CraftPlayer`

这些类不是稳定 Bukkit API。旧版要求从某个具体 Paper/Leaves 服务端复制 NMS JAR 到 `libs/`，并把特定版本的字段、构造器签名固化在字节码中。

1.3.0 改为运行时反射：

- 通过玩家 `getHandle()` 和连接对象定位 Netty `Channel`；
- 仅当入站包是 `ServerboundCustomPayloadPacket`，且 payload 是 `DiscardedPayload`、通道 ID 精确匹配时才消费；
- 发送端运行时解析 `Identifier`、`DiscardedPayload` 和 `ClientboundCustomPayloadPacket`，并匹配可用构造器；
- 反射或 NMS 结构不匹配时返回失败，由调用方回退到 Bukkit `sendPluginMessage`；
- 其他网络包继续向下传递，不被桥接器拦截。

因此构建不再需要 `paper-server-*.jar`、`leaves-server-*.jar` 或手动复制 Netty JAR。Netty 仅以 `compileOnly` 方式引用，运行时由 Paper 提供。

### 2. Paper API 编译基线

`build.gradle.kts` 使用 `paper-api:26.2.build.135-stable`。`plugin.yml` 的 `api-version` 设置为 `26.2`，不再宣称兼容 26.1。


### 4. Fabric / NeoForge 客户端负载封装差异

Fabric 26.3 / YSM 2.6.6.6 与 NeoForge 26.1.2 / YSM 2.6.5 hotfix 共用
`yes_steve_model:2_6_0` 通道，但客户端负载 codec 的字节封装并不相同：

- Fabric：`YsmRawPayload` 按 `readByteArray()` 解码，负载前需要 VarInt 长度。
- NeoForge：YSM 2.6.5 hotfix 以首字节作为 YSM discriminator，负载必须保持裸字节。

不能再用一个全局 `payloadWrapped` 布尔值决定所有玩家的发送格式。1.3.1 改为按玩家保存
`YsmPayloadFraming`，通过 Paper `Player#getClientBrandName()` 识别 `fabric`、`neoforge` / `forge`，
再分别封装每位玩家的出站负载。Velocity 会在客户端品牌后附加代理标识，因此采用包含匹配而非全字符串相等。

入站负载根据当前玩家的 framing 解析；无法识别品牌时不盲目发送首个 YSM 包，并记录品牌值，避免再次把
`51` 误读成数组长度。经 Velocity 转发时必须实测 Paper 是否能取得原始客户端品牌；如果返回 null 或仅返回
无法识别的代理品牌，自动选择就无法成立，需要先解决品牌转发问题。

本节的目标客户端为 Fabric 26.3 / YSM 2.6.6.6 与 NeoForge 26.1.2 / YSM 2.6.5 hotfix；
传输 helper 的本地测试不等同于完整 Paper / Velocity 实服兼容验证。

### 3. 运行时回退策略

原生桥接安装失败、当前 NMS 类/构造器不可用或发送失败时，调用方继续尝试 Bukkit 插件消息通道。此回退可提高容错性，但不能保证所有服务端版本都会把未注册的自定义负载交给 Bukkit Messenger；必须通过真实客户端联机测试确认。

## 构建

要求 JDK 25 与 Gradle 9.x：

```bash
gradle clean build --no-daemon --console=plain
```

输出：

- `build/libs/YSMSync-1.3.0.jar`
- `build/libs/YSMSync-1.3.0-full.jar`

不再需要运行 `prepare-libs.sh`。

## 尚待完成的验证

本次源码移植完成后，必须在真实 Paper 环境补齐以下验证，才能将相应版本标记为已支持：

1. Paper 26.2 build 135：插件加载、玩家进服、原生 C2S/S2C CustomPayload。
2. Paper 26.3：重复上述测试，确认 NMS 反射匹配和回退行为。
3. ModernYSM / OpenYSM 客户端：握手、模型目录、分块下载、模型切换、动画广播。
4. Bukkit Messenger 回退：确认不会丢包或重复处理。
5. Folia：当前桥接仍需单独核对调度器线程约束，不因 `folia-supported: true` 就推定已验证。

在这些测试通过前，26.2+ 是移植目标范围，不是已完成的兼容性认证。
