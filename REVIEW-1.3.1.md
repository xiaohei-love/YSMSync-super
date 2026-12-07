# YSMSync 1.3.1 源码复核修订记录

## 本轮修订

1. `YsmPayloadTransport.decodeInbound` 从无条件返回 RAW 的兜底逻辑改为返回可空的 `DecodedYsmPayload`。
2. 对入站包检查已知 C2S discriminator、完整且规范的 VarInt 长度前缀、长度一致性；拒绝空包、未知 discriminator、截断、溢出及非规范 VarInt。
3. 未识别或损坏的消息不再自动把玩家的出站 framing 改为 RAW。
4. 识别到确定的协议格式与缓存不同时，按已识别消息修正该玩家 framing。
5. 无品牌且同一字节序列同时符合 RAW 与 VarInt envelope 时，拒绝猜测。
6. Paper 原生桥接不再只接受 `DiscardedPayload` 具体类；现在按 channel ID 和 `byte[]` / `ByteBuf` 数据访问器提取。没有兼容数据访问器的对象继续交由 Paper 后续处理器处理。
7. 新增 15 个传输层测试用例。

## 已执行的检查

- Kotlin 传输 helper 使用本机 Kotlin 1.9.0 / JDK 21 编译成功。
- 15 个测试方法使用本地轻量 JUnit API 兼容 stub 编译并执行，15/15 通过。该结果不是 Gradle 的官方 JUnit 测试运行结果。
- `PaperYsmPayloadBridge.java` 使用临时 Netty / Bukkit API stub 进行 Java 语法和类型检查，通过。该结果不是 Paper 真实依赖下的完整构建。

## 尚未完成 / 不能宣称通过

- 当前环境只有 JDK 21，没有 Gradle 命令；项目 `build.gradle.kts` 要求 JDK 25，源码 ZIP 也没有 Gradle Wrapper。
- 没有构建 `YSMSync-1.3.1.jar` 或 `YSMSync-1.3.1-full.jar`。
- 没有在真实 Paper 26.2/26.3 服务端验证原生 CustomPayload 收发。
- 没有验证 Velocity 实际转发到 Paper 的 `getClientBrandName()` 内容。
- 没有完成 Fabric 26.3 / YSM 2.6.6.6 与 NeoForge 26.1.2 / YSM 2.6.5 的真实双端联机测试。

## 协议歧义说明

Fabric 的 VarInt 长度前缀可能恰好等于合法 C2S 包 ID。例如长度为 7 的 Fabric 包首字节为 `0x07`，而 `7` 本身也是合法 YSM C2S discriminator。此时相同字节流可以被解释成不同协议包，单靠负载内容不能百分之百识别。因此已知客户端品牌必须可信；未知品牌遇到这种歧义时拒绝猜测。若 Velocity 或其他代理改写品牌，必须先验证品牌转发，不能依赖字节启发式解决所有情况。
