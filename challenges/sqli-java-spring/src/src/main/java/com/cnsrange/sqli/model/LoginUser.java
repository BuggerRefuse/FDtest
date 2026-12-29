package com.cnsrange.sqli.model;

import java.io.Serializable;

/**
 * 登录成功后放入 HttpSession 的用户信息（不含密码）。
 */
public record LoginUser(long id, String username, String displayName, String role) implements Serializable {
}
