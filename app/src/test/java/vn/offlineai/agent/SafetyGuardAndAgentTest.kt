package vn.offlineai.agent

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.offlineai.agent.ai.OfflineAiEngine
import vn.offlineai.agent.core.AgentSettings
import vn.offlineai.agent.core.CooldownManager
import vn.offlineai.agent.core.DeviceHealthSnapshot
import vn.offlineai.agent.data.RepeatMode
import vn.offlineai.agent.scheduler.ScheduledTaskManager
import vn.offlineai.agent.security.SafetyGuard
import vn.offlineai.agent.service.AgentAccessibilityService
import vn.offlineai.agent.service.AgentActionCommand

class SafetyGuardAndAgentTest {

    @Before
    fun resetCustomBlocklist() {
        SafetyGuard.updateCustomBlocklist(emptySet())
    }

    @Test
    fun `SafetyGuard chan tuyet doi ngan hang va vi dien tu Viet Nam`() {
        val blockedVnFinanceApps = listOf(
            "com.vnpay.vpbankonline",      // VPBank NEO
            "vn.vpbank.neo",               // VPBank NEO
            "vn.com.techcombank.bb.app",   // Techcombank
            "com.mbmobile",                // MB Bank
            "com.VCB",                     // Vietcombank
            "com.vnpay.bidv",              // BIDV
            "com.agribank.agribankplus",   // Agribank
            "mobile.acb.com.vn",           // ACB
            "com.tpb.mb.gprsandroid",      // TPBank
            "com.mservice.momotransfer",   // MoMo
            "vn.com.vng.zalopay",          // ZaloPay
            "vn.vnpay.merchant",           // VNPay
            "com.beeasy.airpayvn",         // ShopeePay
            "com.vnid"                     // VNeID
        )

        for (pkg in blockedVnFinanceApps) {
            assertTrue("Phải chặn cứng package tài chính: $pkg", SafetyGuard.isBlocked(pkg))
        }
    }

    @Test
    fun `SafetyGuard cho phep ung dung nhan tin Zalo Messenger SMS Telegram`() {
        val allowedMessagingApps = listOf(
            "com.zing.zalo",
            "com.facebook.orca",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "org.telegram.messenger",
            "com.whatsapp"
        )

        for (pkg in allowedMessagingApps) {
            assertFalse("Không được chặn nhầm ứng dụng nhắn tin: $pkg", SafetyGuard.isBlocked(pkg))
        }
    }

    @Test
    fun `SafetyGuard ho tro nguoi dung tu them packageName vao blocklist`() {
        val customApp = "com.company.internalwallet"
        assertFalse(SafetyGuard.isBlocked(customApp))

        SafetyGuard.updateCustomBlocklist(setOf(customApp))
        assertTrue(SafetyGuard.isBlocked(customApp))

        SafetyGuard.updateCustomBlocklist(emptySet())
        assertFalse(SafetyGuard.isBlocked(customApp))
        assertTrue(SafetyGuard.isBlocked("com.mservice.momotransfer"))
    }

    @Test
    fun `Bo loc bao ve Pin duoi 15 phan tram va Nhiet do qua nong`() {
        // Pin ổn định 60%, nhiệt độ 32°C -> Cho phép chạy LLM
        assertNull(
            DeviceHealthSnapshot.evaluateBypassReason(
                batteryPercent = 60,
                batteryTempCelsius = 32.0f,
                systemThermalStatus = 0
            )
        )

        // Pin dưới 15% (14%) -> Tạm ngưng LLM nặng
        val lowBatteryReason = DeviceHealthSnapshot.evaluateBypassReason(
            batteryPercent = 14,
            batteryTempCelsius = 31.0f,
            systemThermalStatus = 0
        )
        assertNotNull(lowBatteryReason)
        assertTrue(lowBatteryReason!!.contains("14%"))

        // Máy quá nóng (42.5°C) -> Tạm ngưng LLM nặng
        val hotReason = DeviceHealthSnapshot.evaluateBypassReason(
            batteryPercent = 80,
            batteryTempCelsius = 42.5f,
            systemThermalStatus = 0
        )
        assertNotNull(hotReason)
    }

    @Test
    fun `Rule-based truoc AI sau xu ly nhanh cau chao ngan va nhuong cau phuc tap cho LLM`() {
        val prompt = "Đang chạy xe, trả lời ngắn gọn."
        val quick = OfflineAiEngine.matchSimpleRuleReply("Alo?", prompt)
        assertNotNull("Câu chào ngắn phải được Rule Engine xử lý ngay", quick)

        val contextual = OfflineAiEngine.matchSimpleRuleReply(
            "Chiều nay 3h gửi giúp mình bảng báo giá hợp đồng cho khách hàng nhé?",
            prompt
        )
        assertNull("Câu dài có ngữ cảnh phải chuyển tiếp cho OfflineAiEngine LLM", contextual)
    }

    @Test
    fun `Ham nen AccessibilityNodeInfo loai bo node rong va giu lai nut bam van ban`() {
        val emptyBounds = Rect(0, 0, 100, 100)
        // Node container rỗng vô nghĩa -> bị loại bỏ (null)
        val emptyContainer = AgentAccessibilityService.filterMeaningfulNode(
            text = "   ",
            contentDesc = "",
            shortViewId = "root_frame_layout",
            isClickable = false,
            isEditable = false,
            bounds = emptyBounds
        )
        assertNull(emptyContainer)

        // Nút Gửi -> giữ lại với nhãn BTN
        val sendBtn = AgentAccessibilityService.filterMeaningfulNode(
            text = "Gửi",
            contentDesc = "",
            shortViewId = "btn_send",
            isClickable = true,
            isEditable = false,
            bounds = emptyBounds
        )
        assertNotNull(sendBtn)
        assertEquals("BTN", sendBtn!!.role)
        assertEquals("Gửi", sendBtn.label)
    }

    @Test
    fun `ScheduledTaskManager tinh dung so doan tin nhan SMS ASCII 160 va Tieng Viet 70 ky tu`() {
        // 120 ký tự không dấu <= 160 -> 1 tin SMS
        val asciiMsg = "A".repeat(120)
        assertEquals(1, ScheduledTaskManager.estimateSmsSegments(asciiMsg))

        // 170 ký tự không dấu > 160 -> 2 tin SMS (chia mỗi phần 153)
        val longAscii = "A".repeat(170)
        assertEquals(2, ScheduledTaskManager.estimateSmsSegments(longAscii))

        // 80 ký tự tiếng Việt có dấu > 70 -> 2 tin SMS (UCS-2)
        val vietnameseMsg = "Xin chào buổi sáng tốt lành! ".repeat(3) // > 70 ký tự có dấu
        assertEquals(2, ScheduledTaskManager.estimateSmsSegments(vietnameseMsg))
    }

    @Test
    fun `ScheduledTaskManager tinh dung chu ky lap ONCE DAILY WEEKLY`() {
        val base = 1_700_000_000_000L
        val now = base + 5_000L

        assertNull(ScheduledTaskManager.computeNextTriggerMillis(base, RepeatMode.ONCE, now))
        assertEquals(
            base + 24L * 60L * 60L * 1000L,
            ScheduledTaskManager.computeNextTriggerMillis(base, RepeatMode.DAILY, now)
        )
        assertEquals(
            base + 7L * 24L * 60L * 60L * 1000L,
            ScheduledTaskManager.computeNextTriggerMillis(base, RepeatMode.WEEKLY, now)
        )
    }

    @Test
    fun `Export va Import cau hinh JSON giu nguyen thiet lap va tu loc bo package ngan hang`() {
        val original = AgentSettings(
            dryRun = true,
            autoReplyEnabled = true,
            systemPrompt = "Đang họp, nhắn lại sau.",
            cooldownSeconds = 45,
            humanApprovalRequired = true,
            customBlockedPackages = setOf("com.custom.blocked"),
            // Giả sử có ai đó sửa tay file JSON chèn MoMo vào enabledMessagingApps -> Import phải tự lọc bỏ!
            enabledMessagingApps = setOf("com.zing.zalo", "com.mservice.momotransfer")
        )

        val exportedJson = original.toExportJson()
        val imported = AgentSettings.fromImportJson(exportedJson).getOrThrow()

        assertTrue(imported.dryRun)
        assertEquals("Đang họp, nhắn lại sau.", imported.systemPrompt)
        assertEquals(45, imported.cooldownSeconds)
        assertTrue(imported.humanApprovalRequired)
        assertTrue("com.custom.blocked" in imported.customBlockedPackages)
        assertTrue("com.zing.zalo" in imported.enabledMessagingApps)
        assertFalse(
            "Import JSON phải tự loại bỏ ứng dụng thuộc SafetyGuard khỏi Auto-Reply",
            "com.mservice.momotransfer" in imported.enabledMessagingApps
        )
    }

    @Test
    fun `CooldownManager chong spam dung 30 giay va Parser JSON LLM hoat dong chinh xac`() {
        var nowMs = 1_000_000L
        val cooldown = CooldownManager(clockMillis = { nowMs })
        val keyA = "com.zing.zalo||nguyen van a"
        cooldown.recordReply(keyA)
        nowMs += 10_000L
        assertEquals(20L, cooldown.remainingCooldownSeconds(keyA, 30))

        val llmRawOutput = """
            ```json
            {"action":"CLICK","text":"Gửi","viewId":"btn_send"}
            ```
        """.trimIndent()
        val extracted = OfflineAiEngine.extractFirstJsonObject(llmRawOutput)
        assertNotNull(extracted)
        val cmd = AgentActionCommand.fromJson(extracted!!).getOrThrow()
        assertEquals("CLICK", cmd.action)
        assertEquals("Gửi", cmd.text)
    }
}
