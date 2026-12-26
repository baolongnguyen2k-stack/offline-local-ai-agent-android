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
import vn.offlineai.agent.core.OfflineNotificationParser
import vn.offlineai.agent.data.QuickNoteCategory
import vn.offlineai.agent.data.RepeatMode
import vn.offlineai.agent.english.EnglishCoachModule
import vn.offlineai.agent.english.RoleplayTopic
import vn.offlineai.agent.scheduler.ScheduledTaskManager
import vn.offlineai.agent.security.SafetyGuard
import vn.offlineai.agent.service.AgentAccessibilityService
import vn.offlineai.agent.service.AgentActionCommand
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
    fun `Bo loc bao ve Pin duoi 15 phan tram va Nhiet do qua nong`() {
        assertNull(
            DeviceHealthSnapshot.evaluateBypassReason(
                batteryPercent = 60,
                batteryTempCelsius = 32.0f,
                systemThermalStatus = 0
            )
        )
        assertNotNull(
            DeviceHealthSnapshot.evaluateBypassReason(
                batteryPercent = 14,
                batteryTempCelsius = 31.0f,
                systemThermalStatus = 0
            )
        )
        assertNotNull(
            DeviceHealthSnapshot.evaluateBypassReason(
                batteryPercent = 80,
                batteryTempCelsius = 42.5f,
                systemThermalStatus = 0
            )
        )
    }

    @Test
    fun `Smart Relay rut gon thong bao dai duoi 60 ky tu cho Huawei Watch Fit SE`() {
        val longText = "Chiều nay nhớ mang theo hồ sơ thiết kế kiến trúc hệ thống sang phòng họp tầng 5 lúc 15h30 nhé!"
        val watchSummary = OfflineAiEngine.compressForWatchDeterministic(longText)
        assertTrue("Tóm tắt đồng hồ phải dưới 60 ký tự", watchSummary.length < 60)
    }

    @Test
    fun `OfflineNotificationParser tach dung ma van don Shopee OTP giao hang va lich hen`() {
        val deliveryNotes = OfflineNotificationParser.parseNotification(
            sourceLabel = "Zalo • Shopee",
            title = "Shopee Express",
            message = "Đơn hàng mã vận đơn SPXVN068291452 đang giao. Mã nhận hàng của bạn là 482910."
        )
        assertTrue(deliveryNotes.any { it.category == QuickNoteCategory.TRACKING && it.extractedCodeOrTitle == "SPXVN068291452" })
        assertTrue(deliveryNotes.any { it.category == QuickNoteCategory.DELIVERY_OTP && it.extractedCodeOrTitle == "482910" })

        val appointmentNotes = OfflineNotificationParser.parseNotification(
            sourceLabel = "Zalo • Minh",
            title = "Minh",
            message = "Tối nay hẹn 19h30 họp dự án tại Highlands Coffee Nguyễn Huệ nhé!"
        )
        val appt = appointmentNotes.firstOrNull { it.category == QuickNoteCategory.APPOINTMENT }
        assertNotNull(appt)
        assertTrue(appt!!.extractedCodeOrTitle.contains("19:30"))
        assertTrue(appt.eventLocation.contains("Highlands Coffee"))
    }

    @Test
    fun `SmsRemoteReceiver doi chieu chinh xac so dien thoai tin cay Viet Nam`() {
        assertTrue(SmsRemoteReceiver.isTrustedPhoneMatch("+84912345678", "0912345678"))
        assertTrue(SmsRemoteReceiver.isTrustedPhoneMatch("0912345678", "84912345678"))
        assertFalse(SmsRemoteReceiver.isTrustedPhoneMatch("0988888888", "0912345678"))
    }

    @Test
    fun `Focus Mode hoat dong dung khung gio 20h den 22h va uu tien lien he`() {
        val settings = AgentSettings(
            focusModeEnabled = true,
            focusStartHour = 20,
            focusEndHour = 22,
            priorityContacts = "Bố, Mẹ"
        )
        val cal21h = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 21) }
        val cal15h = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 15) }

        assertTrue(settings.isFocusModeActiveNow(cal21h))
        assertFalse(settings.isFocusModeActiveNow(cal15h))
        assertTrue(settings.isPrioritySender("Mẹ yêu"))
        assertFalse(settings.isPrioritySender("Shop Khuyến Mãi"))
    }

    @Test
    fun `EnglishCoachModule sua ngu phap va cham diem phat am chinh xac`() {
        val coach = EnglishCoachModule.buildOfflineRoleplayCoach(
            topic = RoleplayTopic.WORK_MEETING,
            userText = "yesterday i go to office and discuss about the project"
        )
        assertTrue(coach.naturalSuggestion.contains("Yesterday I went"))
        assertFalse(coach.naturalSuggestion.contains("discuss about"))

        val exactScore = EnglishCoachModule.evaluatePronunciation(
            targetSentence = "Thank you for this great opportunity",
            spokenTranscript = "thank you for this great opportunity"
        )
        assertEquals(100, exactScore.accuracyPercent)
    }

    @Test
    fun `Ham nen AccessibilityNodeInfo va ScheduledTaskManager va Export JSON hoat dong dung`() {
        val emptyBounds = Rect(0, 0, 100, 100)
        assertNull(
            AgentAccessibilityService.filterMeaningfulNode("", "", "layout", false, false, emptyBounds)
        )
        val sendBtn = AgentAccessibilityService.filterMeaningfulNode("Gửi", "", "btn_send", true, false, emptyBounds)
        assertEquals("BTN", sendBtn?.role)

        assertEquals(2, ScheduledTaskManager.estimateSmsSegments("Xin chào buổi sáng tốt lành! ".repeat(3)))

        val base = 1_700_000_000_000L
        assertEquals(
            base + 24L * 3600_000L,
            ScheduledTaskManager.computeNextTriggerMillis(base, RepeatMode.DAILY, base + 1000L)
        )

        val original = AgentSettings(
            systemPrompt = "Đang họp.",
            enabledMessagingApps = setOf("com.zing.zalo", "com.mservice.momotransfer")
        )
        val imported = AgentSettings.fromImportJson(original.toExportJson()).getOrThrow()
        assertFalse("com.mservice.momotransfer" in imported.enabledMessagingApps)
        assertTrue("com.zing.zalo" in imported.enabledMessagingApps)

        val cooldown = CooldownManager(clockMillis = { 10_000L })
        cooldown.recordReply("zalo|a")
        assertEquals(30L, cooldown.remainingCooldownSeconds("zalo|a", 30))

        val cmd = AgentActionCommand.fromJson("""{"action":"CLICK","text":"Gửi"}""").getOrThrow()
        assertEquals("CLICK", cmd.action)
    }
}
