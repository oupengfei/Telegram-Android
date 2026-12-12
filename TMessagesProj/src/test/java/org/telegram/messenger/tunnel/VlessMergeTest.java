package org.telegram.messenger.tunnel;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 核心不变量：更新订阅**绝不能**影响手动添加的节点。
 * 这里用纯函数模拟"更新订阅"的完整过程，把这条不变量钉死。
 */
public class VlessMergeTest {

    private static final String M1 = "vless://11111111-2222-3333-4444-555555555555@m1.example:443?security=tls#M1";
    private static final String M2 = "vless://22222222-3333-4444-5555-666666666666@m2.example:443?security=tls#M2";
    private static final String S1 = "vless://33333333-4444-5555-6666-777777777777@s1.example:443?security=tls#S1";
    private static final String S2 = "vless://44444444-5555-6666-7777-888888888888@s2.example:443?security=tls#S2";
    private static final String S3 = "vless://55555555-6666-7777-8888-999999999999@s3.example:443?security=tls#S3";

    @Test
    public void manualComesFirstAndSubAppended() {
        List<String> merged = VlessStore.merge(Arrays.asList(M1, M2), Arrays.asList(S1, S2));
        assertEquals(Arrays.asList(M1, M2, S1, S2), merged);
    }

    @Test
    public void duplicateSubscriptionLinkIsDropped() {
        // 订阅里重复出现了手动节点 M1，合并后只保留一次且在手动的顺序位置
        List<String> merged = VlessStore.merge(Arrays.asList(M1, M2), Arrays.asList(S1, M1));
        assertEquals(Arrays.asList(M1, M2, S1), merged);
    }

    @Test
    public void emptySubscriptionKeepsManualIntact() {
        List<String> merged = VlessStore.merge(Arrays.asList(M1, M2), new ArrayList<>());
        assertEquals(Arrays.asList(M1, M2), merged);
    }

    @Test
    public void nullInputsAreSafe() {
        assertEquals(0, VlessStore.merge(null, null).size());
        assertEquals(Arrays.asList(M1), VlessStore.merge(Arrays.asList(M1), null));
    }

    @Test
    public void subscriptionUpdateNeverTouchesManualNodes() {
        // 更新前：手动 2 条 + 订阅 2 条
        List<String> manual = Arrays.asList(M1, M2);
        List<String> sub = Arrays.asList(S1, S2);
        assertEquals(4, VlessStore.merge(manual, sub).size());

        // 更新订阅：整体替换为 S3
        List<String> newSub = Arrays.asList(S3);

        // 手动节点逐条不变、顺序不变
        assertEquals(Arrays.asList(M1, M2), manual);
        List<String> merged = VlessStore.merge(manual, newSub);
        assertEquals(Arrays.asList(M1, M2, S3), merged);
        assertTrue(merged.contains(M1));
        assertTrue(merged.contains(M2));
        assertFalse(merged.contains(S1));
        assertFalse(merged.contains(S2));
    }

    @Test
    public void subscriptionUpdateToEmptyKeepsManualNodes() {
        // 线上策略是"空结果不覆盖"，但即使真被清空，手动节点也必须还在
        List<String> merged = VlessStore.merge(Arrays.asList(M1, M2), new ArrayList<>());
        assertEquals(2, merged.size());
    }

    @Test
    public void containsDetectsExistingNode() {
        assertTrue(VlessStore.contains(Arrays.asList(M1, M2), M2));
        assertFalse(VlessStore.contains(Arrays.asList(M1, M2), S1));
        assertFalse(VlessStore.contains(null, M1));
        assertFalse(VlessStore.contains(Arrays.asList(M1), null));
    }

    @Test
    public void containsIgnoresSurroundingWhitespace() {
        assertTrue(VlessStore.contains(Arrays.asList(M1), "  " + M1 + "  "));
    }
}
