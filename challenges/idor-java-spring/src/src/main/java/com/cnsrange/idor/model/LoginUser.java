package com.cnsrange.idor.model;

import java.io.Serializable;

/**
 * 登录会话中保存的最小用户信息；不包含密码哈希或其他敏感字段。
 */
public record LoginUser(long id, String username, String displayName, String role) implements Serializable {
}
