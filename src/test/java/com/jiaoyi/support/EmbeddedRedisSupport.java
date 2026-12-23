package com.jiaoyi.support;

import java.io.IOException;
import java.net.ServerSocket;

import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import redis.embedded.RedisServer;

/**
 * 测试共享的嵌入式 Redis 服务端：首次使用时在随机端口启动，并在 JVM 退出时停止。
 */
public final class EmbeddedRedisSupport {

    private static RedisServer server;
    private static int port = -1;

    private EmbeddedRedisSupport() {
    }

    /** 返回嵌入式 Redis 端口；首次调用时启动服务端。 */
    public static synchronized int port() {
        if (server == null) {
            try {
                int chosenPort = freePort();
                RedisServer started = RedisServer.newRedisServer()
                        .bind("127.0.0.1")
                        .port(chosenPort)
                        .setting("maxmemory 128M")
                        .build();
                started.start();
                server = started;
                port = chosenPort;
                Runtime.getRuntime().addShutdownHook(new Thread(EmbeddedRedisSupport::stop, "embedded-redis-stop"));
            } catch (IOException e) {
                throw new IllegalStateException("无法启动测试用嵌入式 Redis", e);
            }
        }
        return port;
    }

    /** 清理测试期间写入的 Redis 数据，避免用例之间互相污染缓存与限流计数。 */
    public static void flush(StringRedisTemplate redisTemplate) {
        redisTemplate.execute((RedisCallback<Object>) connection -> {
            connection.serverCommands().flushDb();
            return null;
        });
    }

    private static synchronized void stop() {
        if (server != null) {
            try {
                server.stop();
            } catch (IOException ignored) {
                // JVM 退出阶段忽略停止异常。
            }
            server = null;
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }
}
