package com.cnsrange.ssrf.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 极简 RESP 客户端：仅供应用内部访问内网 Redis（健康检查与 /verify 读取期望 Flag）。
 * 每次命令使用独立短连接，带连接/读取超时；不对外暴露任何 Redis 管理能力。
 */
@Component
public class RedisClient {

    private static final int CONNECT_TIMEOUT_MS = 1200;
    private static final int READ_TIMEOUT_MS = 1500;

    private final String host;
    private final int port;

    public RedisClient(@Value("${app.redis.host:redis}") String host,
                       @Value("${app.redis.port:6379}") int port) {
        this.host = host;
        this.port = port;
    }

    /** 返回 PONG 视为可用；任何异常均按不可用处理。 */
    public boolean ping() {
        try {
            Object reply = command("PING");
            return "PONG".equals(reply);
        } catch (Exception e) {
            return false;
        }
    }

    /** GET 一个字符串键；键不存在或 Redis 不可用时返回 null。 */
    public String get(String key) {
        try {
            Object reply = command("GET", key);
            return reply instanceof String value ? value : null;
        } catch (Exception e) {
            return null;
        }
    }

    private Object command(String... parts) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            OutputStream out = socket.getOutputStream();
            StringBuilder request = new StringBuilder();
            request.append('*').append(parts.length).append("\r\n");
            for (String part : parts) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                request.append('$').append(bytes.length).append("\r\n").append(part).append("\r\n");
            }
            out.write(request.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
            return readReply(new BufferedInputStream(socket.getInputStream()));
        }
    }

    private Object readReply(InputStream in) throws IOException {
        int type = in.read();
        if (type < 0) {
            throw new IOException("empty redis reply");
        }
        switch (type) {
            case '+':
                return readLine(in);
            case '-':
                throw new IOException("redis error: " + readLine(in));
            case ':':
                return Long.parseLong(readLine(in));
            case '$': {
                int length = Integer.parseInt(readLine(in));
                if (length < 0) {
                    return null;
                }
                byte[] data = in.readNBytes(length);
                if (data.length != length) {
                    throw new IOException("truncated redis bulk reply");
                }
                readLine(in);
                return new String(data, StandardCharsets.UTF_8);
            }
            case '*': {
                int count = Integer.parseInt(readLine(in));
                if (count < 0) {
                    return null;
                }
                List<Object> items = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    items.add(readReply(in));
                }
                return items;
            }
            default:
                throw new IOException("unexpected redis reply type: " + type);
        }
    }

    /** 读取一行（以 CRLF 结束），返回不含 CRLF 的文本。 */
    private String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int previous = -1;
        int current;
        while ((current = in.read()) != -1) {
            if (previous == '\r' && current == '\n') {
                byte[] bytes = buffer.toByteArray();
                return new String(bytes, 0, bytes.length - 1, StandardCharsets.UTF_8);
            }
            buffer.write(current);
            previous = current;
        }
        throw new IOException("unexpected end of redis reply");
    }
}
