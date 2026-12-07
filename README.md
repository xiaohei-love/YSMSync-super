# YSMSync super— Paper 26.2+ × YSM 2.6.x 版

> 注意：本服务端插件目前出现使用代理端的服务器出现Neoforge无法正常加载模型的BUG，fabric仍然正常，正在修复此问题

本插件实在YSMsync的基础上实现了跨越式加载器加载模型，让不同的加载器玩家都能与ysmsync-super成功握手加载模型，本插件为Deepseek 哈尼尔斯制作，ChatGPT前期移植。
若您想让不同版本的伙伴进入服务器，请下载ViaVersion，ViaRewind，ViaBackwards，YSMsync super不会因版本不同而拦截[目前在客户端安装官方YSM模组26.1.2neoforge，1.21.11fabric测试，均与ysmsync-super握手成功]。
若出现了ysm模组报错，请到lssues上传截图，latest.log日志等，以便更好的定位故障，为后续版本修复提供基础。
Yes Steve Model（YSM）服务端同步插件，目标适配 **Minecraft 26.2 及以上 Paper 26.2** 服务端，
并适配 **Fabric 与 NeoForge 客户端的 YSM 2.6.x** 模型同步协议。

原项目：[memzgbl/ysmsync](https://github.com/memzgbl/ysmsync)（面向 Paper/Purpur 1.19.4）。

> 本分支在保留 YSMSync 原有模型管理、网页门户的基础上，
> 新增 **YSM 2.6.x 协议适配**，并按 Fabric / NeoForge 客户端的 CustomPayload 字节封装差异逐玩家选择传输格式。
> 完整的移植过程、协议细节和踩坑记录见 **[PORTING.md](PORTING.md)**，
> 版本变更历史见 **[CHANGELOG.md](CHANGELOG.md)**。

---

## 重要：版本对应关系

| 组件 | 版本 |
| --- | --- |
| 服务端 | **Paper 26.2+**（以 Paper 26.2 build 135 API 为编译基线） |
| 服务端 Java | **Java 25**（必须） |
| 客户端 Minecraft | Fabric 26.3、1.21.11；NeoForge 26.1.2（当前测试目标） |
| 客户端模组 | **Fabric：YSM 2.6.6.6（MC 26.3）；NeoForge：YSM 2.6.5 hotfix（MC 26.1.2）Fabric：YSM 2.6.5.9（特殊版本）（MC 1.21.11）**（当前适配目标，仍需实服验证） |
| 协议通道 | `yes_steve_model:2_6_0` |
| 插件版本 | **1.3.3（官方 2.6.5 目录兼容 + 自检/诊断）** |

> 注意：服务端插件支持 Paper 26.2+，不代表官方 YSM 客户端也支持 Minecraft 26.2+。
> 官方 YSM 2.6.5 文档列出的 NeoForge 版本为 26.1.2；ModernYSM 上游当前 README 列出的构建目标为 26.3（Fabric / NeoForge / Forge）和 26.4-rc-1（Fabric），没有列出 26.2。
> 插件处理的是 `yes_steve_model:2_6_0` 协议通道，不能替客户端补齐缺失的游戏版本适配。请按客户端实际构建版本选择服务端和 ViaVersion 等兼容层。

---

## 功能

- **模型同步**：客户端进服后自动完成加密握手、拉取模型目录、分块下载模型（带限速）
- **模型切换**：客户端在选择界面点选后立即生效，并广播给其他玩家
- **额外动画**：客户端按 Z / 动画轮盘触发的动作会在所有玩家客户端上播放
- **网页门户**：在浏览器里上传、授权、使用模型，终末地（Endfield）风格界面，支持深浅配色
- **模型上传**：网页端可批量上传 `.ysm`，服务端解析校验后立即加入同步
- **限速控制**：可按单玩家与全局限制同步带宽

---

## 两个构建产物

内置模型体积差别较大，所以提供两个产物，**代码完全一致，只有内置模型资源不同**：

| 产物 | 大小 | 内置模型 | 适用 |
| --- | --- | --- | --- |
| `YSMSync-1.3.3.jar` | 约 3.5 MB | `misc`（杂项）4 个 | 体积小巧，模型都由玩家自己上传 |
| `YSMSync-1.3.3-full.jar` | 约 23 MB | `misc` 4 个 + `wine_fox`（酒狐）22 个 | 内置全套官方内置模型 |

内置模型会在首次启动时自动释放到 `plugins/YSMSync/models/builtin/`，
也可以在这个目录里直接增删模型（改成 `.ysm` 文件放进 `models/custom/` 亦可）。

> 内置资源均来自 ModernYSM / OpenYSM 的 `assets/yes_steve_model/builtin/`。
> 酒狐模型含 WebP 贴图，需要插件内置的 ImageStream 解码库支持（已打包，无需额外安装）。

---

## 安装

1. 把 `YSMSync-1.3.3.jar`（或 `-full` 全量版）放进服务端 `plugins/` 目录
2. 启动服务端（JDK 25）
3. 确认日志出现：

```
[YSMSync] YSM 2.6.x protocol support enabled (channel: yes_steve_model:2_6_0).
[YSMSync] All models has been loaded! Currently has 6 models loaded.
[YSMSync] YSM web portal: http://0.0.0.0:25584
```

4. 把 `.ysm` 模型放进 `plugins/YSMSync/models/custom/`，或者直接从网页门户上传

玩家进服后应看到：

```
[YSMSync] Player <uuid> starting YSM crypto handshake.
[YSMSync] Player <uuid> completed YSM crypto handshake; sending catalog.
[YSMSync] Player <uuid> requested 6 model(s); queued 6 for transfer.
```

---

## Fabric / NeoForge 传输适配说明

两类客户端共用 `yes_steve_model:2_6_0`，但 CustomPayload 内部字节封装不同。插件按 Paper 提供的客户端品牌逐玩家选择格式：Fabric 使用 VarInt 长度前缀，NeoForge 使用裸 YSM 包体。若日志提示 `client brand` 无法识别，插件会跳过初始 YSM 发送，避免错误封装导致客户端解码断开；经 Velocity 时请确认后端 Paper 能读取到带有 `fabric` 或 `neoforge` 标识的客户端品牌。

入站数据仅在包 ID / 长度结构能够确认时才自动纠正格式。需要注意：VarInt 长度值可能与合法 YSM C2S 包 ID 重合（例如长度 `7` 与包 ID `7`），这种情况下字节本身存在歧义，必须以可信客户端品牌为准；未知品牌遇到歧义包会拒绝猜测。不要依赖协议启发式来弥补代理对客户端品牌的错误改写。

传输自检已通过 Gradle + JUnit 运行 19 项测试；`gradlew build`（JDK 25）构建通过；
本地 Paper 26.3 测试服上 Fabric 26.3 与 NeoForge 26.1.2 客户端均完成握手/目录同步。
Velocity 品牌透传与 EggMC 实服仍待验证。

## Web 门户

网页门户默认监听 `25584`，用于在浏览器里上传、授权和使用模型。界面是终末地（Arknights: Endfield）风格：
单强调色 `#FFFA00`、切角按钮、细线分区、宽体英文标签配粗体中文，支持深浅两套配色（右下 `◐` 手动切换，
或跟随系统 `prefers-color-scheme`）。

页面标题可以在配置里改，会同时出现在浏览器标签、顶部命令栏和首屏字标上：

```yaml
web-portal:
  # 留空或删掉该行则回退为 "YSMSync 模型中心"
  title: "YSMSync 模型中心"
```

改完执行 `/ysmsync reload` 即可生效，不必重启服务器（页面模板在内置资源里，标题每次请求时读取配置）。
页面资源位于 `src/main/resources/web/index.html`，纯静态单文件，不依赖任何外部 CDN、字体或网络请求。

效果图见 `docs/screenshots/`：`portal-light.png`、`portal-dark.png`、`portal-admin.png`、`portal-phone.png`。

---

## 配置要点

`plugins/YSMSync/config.yml`：

```yaml
model-sync:
  per-player-rate-limit-mbps: 8.0    # 单玩家同步带宽上限，0 = 不限
  global-rate-limit-mbps: 40.0       # 全服总带宽上限，0 = 不限

model-defaults:
  model-id: "default"                # 玩家模型失效时的回退模型
  texture: "default"

web-portal:
  title: "YSMSync 模型中心"
  enabled: true
  host: "0.0.0.0"
  port: 25584
  sync-check-interval-seconds: 30
  max-upload-bytes: 16777216
  admin-users:                       # 允许管理（含删除）门户模型的账户
    - admin
```

改完执行 `/ysmsync reload`（会同时重载 `config.yml` 与模型缓存）。

---

## 命令

| 命令 | 说明 |
| --- | --- |
| `/ysmsync reload` | 重载配置与模型缓存 |
| `/ysmsync setmodel <玩家> <模型ID> [贴图]` | 设置指定玩家的模型 |
| `/ysmsyncweb bind <绑定码>` | 在游戏内绑定网页账户 |

---

## 常见问题

### 端口 25584 被占用

插件会打印：

```
[YSMSync] 无法在 0.0.0.0:25584 启动 YSM Web 门户（Address already in use）。
          模型同步功能不受影响，如需网页管理请修改 config.yml 的 web-portal.port，
          或设置 web-portal.enabled=false 关闭该提示。
```

**模型同步照常工作**，只是网页管理不可用。换端口或关闭即可：

```yaml
web-portal:
  port: 25585
  # enabled: false
```

### 客户端进服崩溃 `ByteArray with size 51 is bigger than allowed 7`

这是 payload 长度前缀缺失导致的旧问题，1.2.1 已修复。
如果仍出现，确认服务端跑的是 1.2.1 及以上版本。

### NeoForge 客户端进服后断开（`IndexOutOfBoundsException: readerIndex(...) ...`）

NeoForge 版 YSM 2.6.5 的 `yes_steve_model:2_6_0` codec 把负载**首字节当作包 ID**，
不认 VarInt 长度前缀；Fabric 的 `readByteArray()` 则相反，必须带长度前缀。
如果服务端仍用「给所有客户端统一加前缀」的旧构建，7 字节版本检查会变成
`07 33 05 "2.6.0"`，客户端按 ID 7（`C2SPlayAnimation`，客户端→服务端包）解码后
读到末尾越界，直接断线。

1.3.2 起发送前会自检（1.3.3 继续沿用），遇到不合法的 S2C 包 ID 直接拒发并告警：

```
[YSMSync] Refusing to send malformed YSM payload to <player> (framing RAW):
packet id 7 is not a server->client YSM packet. head=07 33 05 32 2e 36 2e 30 (8 bytes)
```

排查顺序：

1. 启动日志确认版本：`[YSMSync] Enabling YSMSync v1.3.3`；
2. 进服时确认分流：`[YSMSync] Selected RAW YSM payload framing for <player> (client brand: neoforge).`
3. 打开 `network.debug-payloads: true`，看每个包实际发出的 `framing`、字节数与首字节；
4. 若经 Velocity 且品牌被吞/被改写，用 `network.framing-override: neoforge`（或 `fabric`）
   临时强制封装做对照实验，确认后再修代理的品牌透传。

> NeoForge 客户端的注册表不区分方向，服务端一旦发出以 `05/07/09/0f/12/17/34` 等
> 客户端→服务端 ID 开头的负载就会断线；1.3.2 起的自检会拦住这类包。

### NeoForge 握手成功、但模型列表为空（只有内置模型）

服务端日志里有 `completed crypto handshake; sending catalog`，客户端也没掉线，
但模型选择界面只列出内置模型 —— 说明客户端丢弃了整个服务端目录。

官方 YSM 2.6.5（NeoForge / Forge）与 OpenYSM 2.6.6.x 对目录（Packet 03）的解析不一致：
官方客户端会继续读取包元数据段，这一段与 OpenYSM 写法不兼容时会整包作废。
1.3.3 起对官方客户端（RAW 封装）改用 BPM 服务端实现验证过的写法
（条目固定 `0 / 0 / 1`、packs 计数 0），代价是该客户端下没有模型分组与封面图标。

确认配置为 `network.catalog-compat: auto`；排障时可用 `official` / `openysm` 强制对照。

### 模型选择界面里图标显示成异常色块

服务端需要下发「资源包（ModelPack）」元数据，客户端才会把模型归到对应分组并显示封面图标。
1.2.1 起已正常下发 `ysm-pack.json` / `ysm-pack.png` 的内容（包括名称、描述、多语言和封面图）。
如果仍有异常，确认服务端日志里没有 `Failed to walk directory` —— 出现该错误通常意味着
内置模型里的 WebP 贴图缺少解码支持（1.2.1 已内置 ImageStream 解码库）。

### 每次进服都显示"同步模型"

这是协议本身的正常流程：客户端每次进服都要重新握手、比对目录。**只要模型没变就不会重新下载**，
日志里不会出现 `requested N model(s)`；出现这一行才说明真的在传输。

### 按 Z 键动作不播放

1.2.1 起已实现 C2S 7 → S2C 21 的动画广播。日志里应能看到：

```
[YSMSync] Player xxx requested animation 'extra6' (index 6, category '').
```

如果打印的是 `which is out of range for model default`，说明当前用的模型
（通常是 `default`）没有那么多额外动画，换一个有更多动画的模型再试。

---

## 从源码构建

需要 **JDK 25** 和 Gradle 9.x。无需复制 Paper 服务端 JAR；NMS 桥接改为运行时反射解析。

```bash
export JAVA_HOME=/usr/lib/jvm/java-25-openjdk
export PATH=$JAVA_HOME/bin:$PATH
gradle build --no-daemon --console=plain
```

产物：`build/libs/YSMSync-1.3.1.jar` 与 `build/libs/YSMSync-1.3.1-full.jar`（shadow 打包，含运行时依赖）。

依赖说明：`paper-api:26.2.build.135-stable` 与 `netty-all:4.2.16.Final` 均为 `compileOnly`；Paper 在运行时提供这些 API。`ysm-core-pure.jar` 和 `imagestream.jar` 由插件打包。

**验证状态：** 已在 JDK 25 + Gradle 9.6 下完成 `gradlew build`（含 19 项单元测试），
并在本地 Paper 26.3 测试服上验证 Fabric 与 NeoForge 客户端可完成握手/目录同步；
Paper 26.2 实服与 Velocity 转发场景尚未验证。

---

## 许可与致谢

- 原插件： [memzgbl/ysmsync](https://github.com/memzgbl/ysmsync)
- 协议与模型格式参考： [ModernYSM](https://github.com/hongshaoluobotou/ModernYSM)（OpenYSM）
- 网页界面设计语言参考：终末地（Arknights: Endfield）风格规范
