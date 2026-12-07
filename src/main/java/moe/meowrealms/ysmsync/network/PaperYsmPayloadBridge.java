package moe.meowrealms.ysmsync.network;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Runtime-adaptive bridge for the YSM CustomPayload channel on Paper 26.2+.
 *
 * <p>No Minecraft/Paper implementation classes are linked at compile time.
 * NMS packet and connection classes are resolved reflectively so a minor
 * Minecraft update does not make the plugin fail class verification before
 * its compatibility fallback can run. Netty remains a server-provided API.
 */
public final class PaperYsmPayloadBridge extends ChannelInboundHandlerAdapter {

    private static final String HANDLER_NAME = "ysmsync_ysm_payload_bridge";
    private static final String CHANNEL_NAME = "yes_steve_model:2_6_0";
    private static final String SERVERBOUND_PACKET =
            "net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket";
    private static final String CLIENTBOUND_PACKET =
            "net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket";
    private static final String IDENTIFIER = "net.minecraft.resources.Identifier";
    private static final String DISCARDED_PAYLOAD =
            "net.minecraft.network.protocol.common.custom.DiscardedPayload";

    private static final Map<UUID, Channel> CHANNELS = new ConcurrentHashMap<>();
    private static final Set<UUID> BRIDGED = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private final Player player;

    private PaperYsmPayloadBridge(Player player) {
        this.player = player;
    }

    public static void inject(Player player) {
        Channel channel = channelOf(player);
        if (channel == null) {
            Bukkit.getLogger().warning("[YSMSync] 无法获取 " + player.getName()
                    + " 的 Netty 通道，回退到 Bukkit 插件消息通道");
            return;
        }

        channel.eventLoop().execute(() -> {
            try {
                ChannelPipeline pipeline = channel.pipeline();
                if (pipeline.get(HANDLER_NAME) != null) {
                    pipeline.remove(HANDLER_NAME);
                }
                if (pipeline.get("decoder") == null) {
                    Bukkit.getLogger().warning("[YSMSync] " + player.getName()
                            + " 的连接管线缺少 decoder，回退到 Bukkit 插件消息通道");
                    return;
                }
                pipeline.addAfter("decoder", HANDLER_NAME, new PaperYsmPayloadBridge(player));
                CHANNELS.put(player.getUniqueId(), channel);
                BRIDGED.add(player.getUniqueId());
                Bukkit.getLogger().log(Level.FINE, "[YSMSync] 已安装原生负载桥: " + player.getName());
            } catch (Throwable throwable) {
                Bukkit.getLogger().log(Level.WARNING,
                        "[YSMSync] 安装原生 YSM 负载桥接失败: " + player.getName(), throwable);
            }
        });
    }

    public static void remove(Player player) {
        BRIDGED.remove(player.getUniqueId());
        Channel channel = CHANNELS.remove(player.getUniqueId());
        if (channel == null) return;

        channel.eventLoop().execute(() -> {
            try {
                if (channel.pipeline().get(HANDLER_NAME) != null) {
                    channel.pipeline().remove(HANDLER_NAME);
                }
            } catch (Throwable ignored) {
                // The connection may already have been closed.
            }
        });
    }

    public static boolean isBridged(Player player) {
        return BRIDGED.contains(player.getUniqueId());
    }

    /** Send a play-stage CustomPayload packet; false requests Bukkit fallback. */
    public static boolean sendClientboundPayload(Player player, byte[] payload) {
        if (player == null || !player.isOnline() || payload == null) return false;

        Channel channel = CHANNELS.get(player.getUniqueId());
        if (channel == null) channel = channelOf(player);
        if (channel == null || !channel.isActive()) return false;

        try {
            Object identifier = createIdentifier(player, CHANNEL_NAME);
            Object discarded = createDiscardedPayload(player, identifier, payload.clone());
            Object packet = createClientboundPacket(player, discarded);
            Channel resolved = channel;
            resolved.eventLoop().execute(() -> {
                if (resolved.isActive()) resolved.writeAndFlush(packet);
            });
            return true;
        } catch (Throwable throwable) {
            Bukkit.getLogger().log(Level.FINE,
                    "[YSMSync] 当前 Paper NMS 不支持原生 CustomPayload 发送，改用 Bukkit 通道", throwable);
            return false;
        }
    }

    @Override
    public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
        if (message != null && isNamedClass(message.getClass(), SERVERBOUND_PACKET)) {
            byte[] payload = extractYsmPayload(message);
            if (payload != null) {
                ClientConnectionManager.onNativeClientMessage(player, payload);
                // Consume only the YSM channel. Every other packet is passed through unchanged.
                return;
            }
        }
        super.channelRead(context, message);
    }

    private static byte[] extractYsmPayload(Object packet) {
        try {
            Object body = invokeNoArgs(packet, "payload");
            if (body == null) return null;

            // Unregistered channels normally arrive as DiscardedPayload, but
            // some Paper/Minecraft builds may expose a compatible payload
            // implementation. Match by channel ID and byte-data accessor
            // instead of requiring one concrete NMS class name.
            Object id = invokeNoArgs(body, "id");
            if (id == null) {
                Object type = invokeNoArgs(body, "type");
                if (type != null) id = invokeNoArgs(type, "id");
            }
            if (id == null || !CHANNEL_NAME.equals(id.toString())) return null;

            Object data = invokeNoArgs(body, "data");
            if (data instanceof byte[] bytes) return bytes.clone();
            if (data instanceof ByteBuf buffer) {
                byte[] bytes = new byte[buffer.readableBytes()];
                buffer.getBytes(buffer.readerIndex(), bytes);
                return bytes;
            }
            // Payload implementations without a byte[]/ByteBuf data accessor
            // are deliberately passed through to Paper's normal decoder.
            return null;
        } catch (Throwable throwable) {
            Bukkit.getLogger().log(Level.FINE,
                    "[YSMSync] 无法从 Paper CustomPayload 提取 YSM 数据，交由后续处理器", throwable);
            return null;
        }
    }

    private static Object createIdentifier(Player player, String value) throws Exception {
        Class<?> type = loadClass(player, IDENTIFIER);
        Method parse = type.getMethod("parse", String.class);
        return parse.invoke(null, value);
    }

    private static Object createDiscardedPayload(Player player, Object identifier, byte[] data) throws Exception {
        Class<?> type = loadClass(player, DISCARDED_PAYLOAD);
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            if (parameters.length == 2
                    && parameters[0].isInstance(identifier)
                    && parameters[1] == byte[].class) {
                constructor.setAccessible(true);
                return constructor.newInstance(identifier, data);
            }
        }
        throw new NoSuchMethodException("No compatible DiscardedPayload(Identifier, byte[]) constructor");
    }

    private static Object createClientboundPacket(Player player, Object payload) throws Exception {
        Class<?> type = loadClass(player, CLIENTBOUND_PACKET);
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            if (parameters.length == 1 && parameters[0].isInstance(payload)) {
                constructor.setAccessible(true);
                return constructor.newInstance(payload);
            }
        }
        throw new NoSuchMethodException("No compatible ClientboundCustomPayloadPacket constructor");
    }

    private static Channel channelOf(Player player) {
        try {
            Object handle = player.getClass().getMethod("getHandle").invoke(player);
            Object packetListener = readMember(handle, "connection");
            Object connection = packetListener == null ? null : readMember(packetListener, "connection");
            if (connection != null) {
                Channel channel = findChannelField(connection);
                if (channel != null) return channel;
            }
            // Last-resort scan for a Netty Channel on the listener/handle objects.
            Channel channel = packetListener == null ? null : findChannelField(packetListener);
            return channel != null ? channel : findChannelField(handle);
        } catch (Throwable throwable) {
            Bukkit.getLogger().log(Level.FINE,
                    "[YSMSync] 定位玩家 Netty 通道失败: " + player.getName(), throwable);
            return null;
        }
    }

    private static Channel findChannelField(Object target) {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!Channel.class.isAssignableFrom(field.getType()) || Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(target);
                    if (value instanceof Channel channel) return channel;
                } catch (Throwable ignored) {
                    // Continue searching fields.
                }
            }
        }
        return null;
    }

    private static Object readMember(Object target, String name) {
        if (target == null) return null;
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                // Try superclass / accessor.
            } catch (Throwable ignored) {
                break;
            }
        }
        return invokeNoArgs(target, name);
    }

    private static Object invokeNoArgs(Object target, String name) {
        if (target == null) return null;
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Method method = type.getDeclaredMethod(name);
                method.setAccessible(true);
                return method.invoke(target);
            } catch (NoSuchMethodException ignored) {
                // Try superclass.
            } catch (Throwable ignored) {
                break;
            }
        }
        try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Class<?> loadClass(Player player, String name) throws ClassNotFoundException {
        ClassLoader loader = player.getClass().getClassLoader();
        return Class.forName(name, true, loader);
    }

    private static boolean isNamedClass(Class<?> type, String expectedName) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (expectedName.equals(current.getName())) return true;
        }
        return false;
    }
}
