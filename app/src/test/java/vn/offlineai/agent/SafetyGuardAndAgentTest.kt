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
import vn.offlineai.agent.core.AgentAction
import vn.offlineai.agent.core.AgentSettings
import vn.offlineai.agent.core.CooldownManager
import vn.offlineai.agent.core.DeviceHealthSnapshot
import vn.offlineai.agent.core.JsonCommandParser
import vn.offlineai.agent.core.OfflineNotificationParser
import vn.offlineai.agent.core.PriorityLevel
import vn.offlineai.agent.data.QuickNoteCategory
import vn.offlineai.agent.data.RepeatMode
import vn.offlineai.agent.english.EnglishCoachModule
import vn.offlineai.agent.english.RoleplayTopic
import vn.offlineai.agent.scheduler.ScheduledTaskManager
import vn.offlineai.agent.security.SafetyGuard
import vn.offlineai.agent.service.AgentAccessibilityService
import vn.offlineai.agent.trigger.SmsRemoteReceiver
import java.util.Calendar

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
            "com.vnpay.Agribank3g",        // Agribank
            "com.agribank.agribankplus",   // Agribank Plus
            "mobile.acb.com.vn",           // ACB
            "com.tpb.mb.gprsandroid",      // TPBank
            "com.mservice.momotransfer",   // MoMo
            "vn.com.vng.zalopay",          // ZaloPay
            "com.vnpay.wallet",            // VNPAY
            "com.shopee.pay",              // ShopeePay
            "com.beeasy.airpayvn",         // ShopeePay
            "com.vnid"                     // VNeID
        )

        for (pkg in blockedVnFinanceApps) {
            assertTrue("Phải chặn cứng package tài chính: $pkg", SafetyGuard.isBlocked(pkg))
        }
        assertFalse("Null packageName không bị coi là blocked", SafetyGuard.isBlocked(null))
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
    fun `JsonCommandParser phan tich an toan va kiem tra cheo SafetyGuard`() {
        // 1. Parse CLICK hợp lệ kèm markdown fence từ LLM
        val rawClick = """
            Tôi sẽ bấm nút Gửi cho bạn:
            ```json
            {"action":"CLICK","target_id":4,"priority":"HIGH","require_confirm":false,"reason":"Bấm nút Gửi"}
            ```
        """.trimIndent()
        val clickCmd = JsonCommandParser.parse(rawClick, currentPkg = "com.zing.zalo")
        assertEquals(AgentAction.CLICK, clickCmd.action)
        assertEquals(4, clickCmd.target_id)
        assertEquals(PriorityLevel.HIGH, clickCmd.priority)

        // 2. CLICK thiếu target_id -> fallback IGNORE
        val invalidClick = JsonCommandParser.parse("""{"action":"CLICK"}""", currentPkg = "com.zing.zalo")
        assertEquals(AgentAction.IGNORE, invalidClick.action)
        assertTrue(invalidClick.reason.contains("target_id"))

        // 3. TYPE_TEXT ép require_confirm = true và chặn nếu thiếu text
        val typeCmd = JsonCommandParser.parse(
            """{"action":"TYPE_TEXT","target_id":1,"text":"  Xin chào bạn  ","require_confirm":false}""",
            currentPkg = "com.zing.zalo"
        )
        assertEquals(AgentAction.TYPE_TEXT, typeCmd.action)
        assertEquals("Xin chào bạn", typeCmd.text)
        assertTrue("TYPE_TEXT bắt buộc require_confirm = true", typeCmd.require_confirm)

        val emptyType = JsonCommandParser.parse("""{"action":"TYPE_TEXT","text":"   "}""")
        assertEquals(AgentAction.IGNORE, emptyType.action)

        // 4. SUMMARIZE_HUD tự động cắt gọn tối đa 60 ký tự cho đồng hồ
        val longHud = "A".repeat(95)
        val hudCmd = JsonCommandParser.parse("""{"action":"SUMMARIZE_HUD","text":"$longHud"}""")
        assertEquals(AgentAction.SUMMARIZE_HUD, hudCmd.action)
        assertEquals(60, hudCmd.text?.length)

        // 5. Chặn ngay khi currentPkg hoặc target_pkg thuộc SafetyGuard
        val blockedCurrent = JsonCommandParser.parse(
            """{"action":"CLICK","target_id":1}""",
            currentPkg = "com.VCB"
        )
        assertEquals(AgentAction.IGNORE, blockedCurrent.action)

        val blockedTarget = JsonCommandParser.parse(
            """{"action":"OPEN_APP","target_pkg":"com.mservice.momotransfer"}""",
            currentPkg = "com.zing.zalo"
        )
        assertEquals(AgentAction.IGNORE, blockedTarget.action)
    }

    @Test
    fun `Bo loc bao ve Pin duoi 15 phan tram va Nhiet do qua nong`() {
        assertNull(
            DeviceHealthSnapshot.evaluateBypassReason(60, 32.0f, 0)
        )
        assertNotNull(
            DeviceHealthSnapshot.evaluateBypassReason(14, 31.0f, 0)
        )
        assertNotNull(
            DeviceHealthSnapshot.evaluateBypassReason(80, 42.5f, 0)
        )
    }

    @Test
    fun `Smart Relay va OfflineNotificationParser hoat dong chinh xac`() {
        val longText = "Chiều nay nhớ mang theo hồ sơ thiết kế kiến trúc hệ thống sang phòng họp tầng 5 lúc 15h30 nhé!"
        assertTrue(OfflineAiEngine.compressForWatchDeterministic(longText).length < 60)

        val deliveryNotes = OfflineNotificationParser.parseNotification(
            sourceLabel = "Zalo • Shopee",
            title = "Shopee Express",
            message = "Đơn hàng mã vận đơn SPXVN068291452 đang giao. Mã nhận hàng của bạn là 482910."
        )
        assertTrue(deliveryNotes.any { it.category == QuickNoteCategory.TRACKING && it.extractedCodeOrTitle == "SPXVN068291452" })
        assertTrue(deliveryNotes.any { it.category == QuickNoteCategory.DELIVERY_OTP && it.extractedCodeOrTitle == "482910" })
    }

    @Test
    fun `SmsRemoteReceiver FocusMode EnglishCoach va Export JSON hoat dong dung`() {
        assertTrue(SmsRemoteReceiver.isTrustedPhoneMatch("+84912345678", "0912345678"))
        assertFalse(SmsRemoteReceiver.isTrustedPhoneMatch("0988888888", "0912345678"))

        val settings = AgentSettings(focusModeEnabled = true, focusStartHour = 20, focusEndHour = 22)
        val cal21h = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 21) }
        assertTrue(settings.isFocusModeActiveNow(cal21h))

        val coach = EnglishCoachModule.buildOfflineRoleplayCoach(
            topic = RoleplayTopic.WORK_MEETING,
            userText = "yesterday i go to office and discuss about the project"
        )
        assertTrue(coach.naturalSuggestion.contains("Yesterday I went"))

        val exactScore = EnglishCoachModule.evaluatePronunciation(
            targetSentence = "Thank you for this great opportunity",
            spokenTranscript = "thank you for this great opportunity"
        )
        assertEquals(100, exactScore.accuracyPercent)

        val emptyBounds = Rect(0, 0, 100, 100)
        assertNull(AgentAccessibilityService.filterMeaningfulNode("", "", "layout", false, false, emptyBounds))
        assertEquals(2, ScheduledTaskManager.estimateSmsSegments("Xin chào buổi sáng tốt lành! ".repeat(3)))
        assertEquals(
            1_700_000_000_000L + 24L * 3600_000L,
            ScheduledTaskManager.computeNextTriggerMillis(1_700_000_000_000L, RepeatMode.DAILY, 1_700_000_001_000L)
        )

        val imported = AgentSettings.fromImportJson(
            AgentSettings(enabledMessagingApps = setOf("com.zing.zalo", "com.mservice.momotransfer")).toExportJson()
        ).getOrThrow()
        assertFalse("com.mservice.momotransfer" in imported.enabledMessagingApps)

        val cooldown = CooldownManager(clockMillis = { 10_000L })
        cooldown.recordReply("zalo|a")
        assertEquals(30L, cooldown.remainingCooldownSeconds("zalo|a", 30))
    }
}
