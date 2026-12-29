package com.cnsrange.csrf.bot;

import org.htmlunit.WebConnection;
import org.htmlunit.WebRequest;
import org.htmlunit.WebResponse;

import java.io.IOException;
import java.net.URL;
import java.util.Set;

/**
 * 管理员预览机器人的出网沙箱：只允许访问容器回环地址上的应用端口与内部预览端口。
 *
 * <p>用户提交的 HTML 可能包含外链图片、脚本或跳转。此包装器在 HtmlUnit 的网络层拒绝
 * 任何非 http、非回环主机或非白名单端口的请求，避免预览内容把机器人当作任意网络代理。</p>
 */
public final class LoopbackOnlyWebConnection implements WebConnection {

    private final WebConnection delegate;
    private final Set<Integer> allowedPorts;

    public LoopbackOnlyWebConnection(WebConnection delegate, Set<Integer> allowedPorts) {
        this.delegate = delegate;
        this.allowedPorts = Set.copyOf(allowedPorts);
    }

    @Override
    public WebResponse getResponse(WebRequest request) throws IOException {
        URL url = request.getUrl();
        if (!"http".equalsIgnoreCase(url.getProtocol())) {
            throw new IOException("blocked by admin preview sandbox: unsupported protocol");
        }
        String host = url.getHost();
        boolean loopback = "127.0.0.1".equals(host)
                || "localhost".equalsIgnoreCase(host)
                || "::1".equals(host)
                || "[::1]".equals(host);
        if (!loopback) {
            throw new IOException("blocked by admin preview sandbox: non-loopback host");
        }
        int port = url.getPort() == -1 ? 80 : url.getPort();
        if (!allowedPorts.contains(port)) {
            throw new IOException("blocked by admin preview sandbox: port not allowed");
        }
        return delegate.getResponse(request);
    }

    @Override
    public void close() throws IOException {
        delegate.close();
    }
}
