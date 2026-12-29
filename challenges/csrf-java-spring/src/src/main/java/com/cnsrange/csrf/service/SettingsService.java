package com.cnsrange.csrf.service;

import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 公告设置：publicFlag 与实例 Flag 的公开状态绑定。
 *
 * <p>初始 publicFlag=false，此时 /api/public/flag 返回 404；只有已登录管理员调用
 * /api/admin/settings/publish（或 /private）才会改变它。</p>
 */
@Service
public class SettingsService {

    private final AtomicBoolean publicFlag = new AtomicBoolean(false);

    public boolean isPublicFlag() {
        return publicFlag.get();
    }

    /**
     * 设置公告公开状态。
     *
     * @return 变更前的状态，用于回执中的 changed 字段
     */
    public boolean setPublicFlag(boolean value) {
        return publicFlag.getAndSet(value);
    }
}
