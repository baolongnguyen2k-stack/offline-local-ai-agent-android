package vn.offlineai.agent.security

import vn.offlineai.agent.core.AgentLogBus

/**
 * Lớp bảo vệ an toàn bắt buộc (Security Guardrail).
 *
 * Chặn cứng toàn bộ ứng dụng ngân hàng, ví điện tử, tài chính, chứng khoán và định danh tại Việt Nam,
 * kết hợp danh sách package tùy chỉnh của người dùng.
 */
object SafetyGuard {

    private const val OWN_PACKAGE = "vn.offlineai.agent"

    val HARDCODED_BLOCKLIST: Set<String> = setOf(
        // --- Ngân hàng thương mại & Ngân hàng số tại Việt Nam ---
        "com.vnpay.vpbankonline",          // VPBank NEO
        "vn.vpbank.neo",                   // VPBank NEO
        "vn.com.techcombank.bb.app",       // Techcombank Mobile
        "com.techcombank.retail",          // Techcombank
        "com.mbmobile",                    // MB Bank
        "com.vcb",                         // Vietcombank (com.VCB)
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
        "vn.com.lpb.lienviet24h",          // LPBank
        "xyz.be.cake",                     // Cake by VPBank
        "io.lifestyle.timo",               // Timo Digital Bank
        "vn.timo.plus",                    // Timo Plus
        "ops.namabank.com.vn",             // Nam A Bank
        "com.vnpay.eximbank",              // Eximbank EDigi
        "com.pvcombank.smartbanking",      // PVConnect
        "vn.banvietbank.mobilebanking",    // BVBank Digimi
        "com.kienlongbank.klbmobile",      // KienlongBank Plus
        "com.baca_bank.mobilebanking",     // Bac A Bank
        "com.vietabank.ezmobile",          // VietABank
        "com.ncb.smartbanking",            // NCB iziMobile
        "com.pgbank.flexiapp",             // PGBank
        "com.vnpay.oceanbank",             // MBV / OceanBank
        "vn.abb.abbmobile",                // ABBANK
        "com.hsbc.hsbcvietnam",            // HSBC Vietnam
        "com.sc.mobilebanking.vn",         // Standard Chartered VN
        "com.shinhan.global.vn.sbank",     // Shinhan SOL Vietnam
        "com.wooribank.smart.wbvn",        // Woori WON Vietnam
        "com.uob.mightydigital.vn",        // UOB TMRW Vietnam

        // --- Ví điện tử & Trung gian thanh toán Việt Nam ---
        "com.mservice.momotransfer",       // MoMo
        "vn.com.vng.zalopay",              // ZaloPay (Zalo chat là com.zing.zalo không bị chặn)
        "vn.vnpay.merchant",               // VNPAY Merchant
        "com.vnpay.wallet",                // Ví VNPAY
        "vdca.vnpay.vn",                   // VNPAY
        "com.bplus.vtpay",                 // Viettel Money
        "com.beeasy.airpayvn",             // ShopeePay
        "com.shopee.pay",                  // ShopeePay
        "com.vtc.pay",                     // VTC Pay
        "vn.smartpay.merchant",            // SmartPay
        "vn.moca.app",                     // Moca
        "vn.payoo",                        // Payoo
        "vn.epay.wallet",                  // 9Pay / ePay

        // --- Tài chính tiêu dùng, Chứng khoán & Crypto ---
        "com.homecredit.myhomecredit.vn",  // Home Credit VN
        "vn.fecredit.snap",                // FE Credit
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

        // --- Định danh điện tử & Ứng dụng OTP / Cấp quyền hệ thống ---
        "com.vnid",                        // VNeID
        "com.google.android.apps.authenticator2",
        "com.azure.authenticator",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller"
    )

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

    fun updateCustomBlocklist(packages: Set<String>) {
        customBlockedPackages = packages
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun addBlockedPackage(packageName: String) {
        if (packageName.isNotBlank()) {
            customBlockedPackages = customBlockedPackages + packageName.trim().lowercase()
        }
    }

    /**
     * Kiểm tra một [packageName] có thuộc danh sách chặn cứng hoặc tùy chỉnh hay không.
     * Nếu `null` hoặc rỗng (ví dụ lệnh BACK/HOME/CLICK không chỉ định `target_pkg`), trả về `false`.
     */
    fun isBlocked(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val normalized = packageName.trim().lowercase()
        if (normalized == OWN_PACKAGE) return true
        if (normalized in HARDCODED_BLOCKLIST) return true
        if (normalized in customBlockedPackages) return true
        if (SENSITIVE_PACKAGE_TOKENS.any { token -> normalized.contains(token) }) return true
        return false
    }

    fun checkAndLogAccess(
        packageName: String?,
        killSwitchActive: Boolean,
        callerTag: String
    ): Boolean {
        if (killSwitchActive) {
            AgentLogBus.security(
                callerTag,
                "Đã chặn thao tác trên '${packageName ?: "screen"}' vì KILL SWITCH đang kích hoạt."
            )
            return false
        }

        if (packageName.isNullOrBlank()) return true
        val normalized = packageName.trim().lowercase()
        if (normalized == OWN_PACKAGE) return false

        if (isBlocked(normalized)) {
            AgentLogBus.security(
                callerTag,
                "CHẶN BỞI SAFETYGUARD: Ngắt mọi thao tác với ứng dụng bảo vệ '$packageName'."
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
