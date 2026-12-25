package vn.offlineai.agent.security

import vn.offlineai.agent.core.AgentLogBus

/**
 * Lớp bảo vệ an toàn bắt buộc (Security Guardrail).
 *
 * Nhiệm vụ:
 * 1. Duy trì danh sách chặn cứng (HARDCODED_BLOCKLIST) không thể bị xóa/ghi đè cho toàn bộ
 *    ứng dụng ngân hàng, ví điện tử, chứng khoán, tài chính và định danh tại Việt Nam.
 * 2. Kết hợp thêm danh sách packageName do người dùng tự cấu hình.
 * 3. Chặn tức thì mọi thông báo từ [NotificationReplyService] và ngắt ngay mọi thao tác
 *    của [AgentAccessibilityService] khi gặp ứng dụng nằm trong danh sách chặn hoặc khi Kill Switch bật.
 */
object SafetyGuard {

    private const val OWN_PACKAGE = "vn.offlineai.agent"

    /**
     * Danh sách chặn cứng (BẤT BIẾN) gồm các ứng dụng Ngân hàng, Ví điện tử, Tài chính Việt Nam & Xác thực.
     * Mọi phần tử lưu ở dạng chữ thường (lowercase) để đối chiếu không phân biệt hoa/thường.
     */
    val HARDCODED_BLOCKLIST: Set<String> = setOf(
        // --- Ngân hàng thương mại & Ngân hàng số tại Việt Nam ---
        "com.vnpay.vpbankonline",          // VPBank NEO (cũ)
        "vn.vpbank.neo",                   // VPBank NEO
        "vn.com.techcombank.bb.app",       // Techcombank Mobile
        "com.techcombank.retail",          // Techcombank
        "com.mbmobile",                    // MB Bank
        "com.vcb",                         // Vietcombank (VCB Digibank - com.VCB)
        "com.vnpay.bidv",                  // BIDV SmartBanking
        "com.vietinbank.ipay",             // VietinBank iPay
        "com.vnpay.agribank3g",            // Agribank E-Mobile Banking
        "com.agribank.agribankplus",       // Agribank Plus
        "mobile.acb.com.vn",               // ACB ONE
        "com.tpb.mb.gprsandroid",          // TPBank Mobile
        "src.com.sacombank",               // Sacombank mBanking
        "com.sacombank.ewallet",           // Sacombank Pay
        "com.vib.myvib2",                  // MyVIB 2.0
        "com.vn.vib.mobileapp",            // MyVIB
        "com.vnpay.hdbank",                // HDBank
        "vn.shb.mbanking",                 // SHB Mobile / SAHA
        "com.shb.smartbanking",            // SHB SmartBanking
        "vn.com.msb.smartbanking",         // MSB mBank
        "com.ocb.omniextra",               // OCB OMNI
        "vn.com.ocb.awe",                  // OCB OMNI 4.0
        "vn.com.seabank.mb1",              // SeAMobile
        "vn.com.lpb.lienviet24h",          // LPBank (LienViet24h)
        "xyz.be.cake",                     // Cake by VPBank
        "io.lifestyle.timo",               // Timo Digital Bank
        "vn.timo.plus",                    // Timo Plus
        "ops.namabank.com.vn",             // Nam A Bank Open Banking
        "com.vnpay.eximbank",              // Eximbank EDigi
        "com.pvcombank.smartbanking",      // PVConnect (PVcomBank)
        "vn.banvietbank.mobilebanking",    // BVBank Digimi
        "com.kienlongbank.klbmobile",      // KienlongBank Plus
        "com.baca_bank.mobilebanking",     // Bac A Bank Mobile Banking
        "com.vietabank.ezmobile",          // VietABank EzMobile
        "com.ncb.smartbanking",            // NCB iziMobile
        "com.pgbank.flexiapp",             // PGBank
        "com.vnpay.oceanbank",             // MBV / OceanBank
        "vn.abb.abbmobile",                // ABBANK Ditizen
        "com.hsbc.hsbcvietnam",            // HSBC Vietnam
        "com.sc.mobilebanking.vn",         // Standard Chartered VN
        "com.shinhan.global.vn.sbank",     // Shinhan SOL Vietnam
        "com.wooribank.smart.wbvn",        // Woori WON Vietnam
        "com.uob.mightydigital.vn",        // UOB TMRW Vietnam

        // --- Ví điện tử & Trung gian thanh toán Việt Nam ---
        "com.mservice.momotransfer",       // Ví MoMo
        "vn.com.vng.zalopay",              // ZaloPay (LƯU Ý: Zalo chat là com.zing.zalo không bị chặn)
        "vn.vnpay.merchant",               // VNPAY Merchant
        "com.vnpay.wallet",                // Ví VNPAY
        "vdca.vnpay.vn",                   // VNPAY App
        "com.bplus.vtpay",                 // Viettel Money
        "com.beeasy.airpayvn",             // ShopeePay
        "com.vtc.pay",                     // VTC Pay
        "vn.smartpay.merchant",            // SmartPay
        "vn.moca.app",                     // Moca
        "vn.payoo",                        // Payoo
        "vn.epay.wallet",                  // 9Pay / ePay

        // --- Tài chính tiêu dùng, Chứng khoán & Crypto phổ biến tại VN ---
        "com.homecredit.myhomecredit.vn",  // Home Credit VN
        "vn.fecredit.SNAP",                // FE Credit
        "com.finaccel.android",            // Kredivo
        "vn.finhay.finhay",                // Finhay
        "com.ssi.iboard",                  // SSI iBoard
        "vn.com.vndirect.stocks",          // VNDIRECT
        "com.vps.smartone",                // VPS SmartOne
        "net.dnse.entradex",               // Entrade X by DNSE
        "com.tcbs.tcinvest",               // TCInvest
        "com.binance.dev",                 // Binance
        "com.okinc.okex.gp",               // OKX
        "com.google.android.apps.walletnfcrel", // Google Wallet
        "com.samsung.android.spay",        // Samsung Wallet / Pay
        "com.paypal.android.p2pmobile",    // PayPal

        // --- Định danh điện tử & Ứng dụng OTP / Bảo mật hệ thống ---
        "com.vnid",                        // VNeID (Định danh điện tử)
        "com.google.android.apps.authenticator2", // Google Authenticator
        "com.azure.authenticator",         // Microsoft Authenticator
        "com.android.permissioncontroller",// Hộp thoại cấp quyền hệ thống Android
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",    // Trình cài đặt gói APK hệ thống
        "com.google.android.packageinstaller"
    )

    /**
     * Bộ từ khóa định danh phụ trợ dành cho các biến thể package ngân hàng/thanh toán tại VN.
     * Được kiểm thử chặt chẽ để KHÔNG chạm tới các app nhắn tin (com.zing.zalo, com.facebook.orca...).
     */
    private val SENSITIVE_PACKAGE_TOKENS: List<String> = listOf(
        ".vnpay.",
        "vnpay.",
        "smartbanking",
        "mobilebanking",
        "momotransfer",
        "zalopay",
        "viettelpay",
        "shopeepay",
        "digibank"
    )

    @Volatile
    private var customBlockedPackages: Set<String> = emptySet()

    /**
     * Đồng bộ danh sách package bị chặn do người dùng thêm từ [AgentConfigRepository].
     */
    fun updateCustomBlocklist(packages: Set<String>) {
        customBlockedPackages = packages
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    /**
     * Kiểm tra xem một [packageName] có bị chặn tuyệt đối hay không.
     * Trả về `true` nếu package rỗng, là chính ứng dụng Agent, thuộc HARDCODED_BLOCKLIST,
     * khớp từ khóa tài chính nhạy cảm, hoặc nằm trong danh sách chặn của người dùng.
     */
    fun isBlocked(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return true
        val normalized = packageName.trim().lowercase()

        // Không bao giờ tự đọc/tự thao tác lên chính ứng dụng Agent để tránh vòng lặp
        if (normalized == OWN_PACKAGE) return true

        if (normalized in HARDCODED_BLOCKLIST) return true
        if (normalized in customBlockedPackages) return true

        if (SENSITIVE_PACKAGE_TOKENS.any { token -> normalized.contains(token) }) {
            return true
        }

        return false
    }

    /**
     * Kiểm tra và ghi log cảnh báo bảo mật nếu [packageName] thuộc vùng cấm.
     * @return `true` nếu ĐƯỢC PHÉP tiếp tục, `false` nếu BỊ CHẶN.
     */
    fun checkAndLogAccess(
        packageName: String?,
        killSwitchActive: Boolean,
        callerTag: String
    ): Boolean {
        if (killSwitchActive) {
            AgentLogBus.security(
                callerTag,
                "Đã chặn thao tác trên '${packageName ?: "unknown"}' vì KILL SWITCH đang kích hoạt."
            )
            return false
        }

        if (packageName.isNullOrBlank()) return false
        val normalized = packageName.trim().lowercase()
        if (normalized == OWN_PACKAGE) return false

        if (isBlocked(normalized)) {
            AgentLogBus.security(
                callerTag,
                "CHẶN BỞI SAFETYGUARD: Bỏ qua và ngắt mọi thao tác với ứng dụng bảo vệ '$packageName'."
            )
            return false
        }
        return true
    }

    fun isHardcodedBlocked(packageName: String): Boolean {
        val normalized = packageName.trim().lowercase()
        return normalized in HARDCODED_BLOCKLIST ||
            SENSITIVE_PACKAGE_TOKENS.any { normalized.contains(it) }
    }
}
