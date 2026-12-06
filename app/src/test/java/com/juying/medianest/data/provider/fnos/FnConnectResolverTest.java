package com.juying.medianest.data.provider.fnos;

import org.junit.Test;

import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * FN ID 判定与中继地址归一化的纯函数测试。
 * resolve() 依赖真实云端服务，不做单测（模拟器端到端覆盖）。
 */
public class FnConnectResolverTest {

    @Test
    public void fnIdAccepted() {
        assertTrue(FnConnectResolver.looksLikeFnId("zknb666"));
        assertTrue(FnConnectResolver.looksLikeFnId("abc"));
        assertTrue(FnConnectResolver.looksLikeFnId("A1b2C3"));
        assertTrue(FnConnectResolver.looksLikeFnId("my-nas_01"));
        // 首尾空格允许（调用方语义：先 trim 再判定）
        assertTrue(FnConnectResolver.looksLikeFnId("  zknb666  "));
    }

    @Test
    public void ipAndDomainRejected() {
        assertFalse(FnConnectResolver.looksLikeFnId("192.168.0.101"));
        assertFalse(FnConnectResolver.looksLikeFnId("fnos.zknb.top"));
        assertFalse(FnConnectResolver.looksLikeFnId("zknb666.5ddd.com"));
    }

    /**
     * 单标签主机名（localhost / mynas）与 FN ID 形态无法区分：
     * 判定函数只管形态（返回 true），由 AddServer 的「解析失败回退主机名直连」兜底。
     */
    @Test
    public void singleLabelHostIsShapeOnly() {
        assertTrue(FnConnectResolver.looksLikeFnId("localhost"));
        assertTrue(FnConnectResolver.looksLikeFnId("mynas"));
    }

    @Test
    public void invalidShapesRejected() {
        assertFalse(FnConnectResolver.looksLikeFnId(null));
        assertFalse(FnConnectResolver.looksLikeFnId(""));
        assertFalse(FnConnectResolver.looksLikeFnId("   "));
        assertFalse(FnConnectResolver.looksLikeFnId("ab"));
        assertFalse(FnConnectResolver.looksLikeFnId("a"));
        // 33 位超长
        StringBuilder long33 = new StringBuilder();
        for (int i = 0; i < 33; i++) {
            long33.append('x');
        }
        assertFalse(FnConnectResolver.looksLikeFnId(long33.toString()));
        // 32 位仍合法
        StringBuilder exact32 = new StringBuilder();
        for (int i = 0; i < 32; i++) {
            exact32.append('x');
        }
        assertTrue(FnConnectResolver.looksLikeFnId(exact32.toString()));
        // 空格、中文、符号
        assertFalse(FnConnectResolver.looksLikeFnId("zknb 666"));
        assertFalse(FnConnectResolver.looksLikeFnId("中文nas"));
        assertFalse(FnConnectResolver.looksLikeFnId("zknb666!"));
        assertFalse(FnConnectResolver.looksLikeFnId("https://zknb666"));
    }

    /** 反射测 private httpsUrl 的地址归一化。 */
    @Test
    public void httpsUrlNormalization() throws Exception {
        Method m = FnConnectResolver.class.getDeclaredMethod("httpsUrl", String.class);
        m.setAccessible(true);
        // 中继地址带 443 -> 省略默认端口
        assertEquals("https://zknb666.5ddd.com",
                m.invoke(null, "zknb666.5ddd.com:443"));
        // 非默认端口保留
        assertEquals("https://host.example.com:5667",
                m.invoke(null, "host.example.com:5667"));
        // 无端口补 https
        assertEquals("https://host.example.com",
                m.invoke(null, "host.example.com"));
        // 已带协议原样/升级为 https
        assertEquals("https://host.example.com",
                m.invoke(null, "https://host.example.com"));
        assertEquals("https://host.example.com",
                m.invoke(null, "http://host.example.com"));
    }
}
