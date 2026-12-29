package com.cnsrange.idor.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 读取实例运行时 Flag。
 *
 * <p>容器入口脚本把调度器注入的 {@code FLAG} 写入 {@code /app/flag}（权限 0600，属主 10001），
 * 随后从进程中移除 {@code FLAG} 环境变量。应用启动时由本服务读取该文件：
 * 值只保存在内存中并写入 H2 的种子订单备注；不会打印到日志，也不会出现在健康检查或页面资源里。</p>
 */
@Service
public class FlagService {

    private static final int MAX_FLAG_LENGTH = 512;

    private final String expectedFlag;

    public FlagService(@Value("${app.flag-file:/app/flag}") String flagFile) {
        this.expectedFlag = readFlag(Path.of(flagFile));
    }

    /** 返回当前实例期望的 Flag；调用方不得回显或记录该值。 */
    public String expectedFlag() {
        return expectedFlag;
    }

    private static String readFlag(Path path) {
        try {
            String value = Files.readString(path, StandardCharsets.UTF_8).trim();
            if (value.isEmpty()) {
                throw new IllegalStateException("instance flag is empty");
            }
            if (value.length() > MAX_FLAG_LENGTH) {
                throw new IllegalStateException("instance flag is too long");
            }
            return value;
        } catch (IOException ex) {
            // 不把文件内容或原始异常信息拼进对外错误；仅给出不含秘密的启动失败原因。
            throw new IllegalStateException("instance flag file is not readable", ex);
        }
    }
}
