# Offline Local AI Agent & English Coach for Android (v2.0 — 100% On-Device Kotlin)

Ứng dụng **Android Native (Kotlin - UTF-8)** đóng vai trò **Local AI Agent tự động hóa thiết bị và hỗ trợ học Tiếng Anh giao tiếp**, chạy **OFFLINE 100%** ngay trên điện thoại (loại bỏ hoàn toàn `android.permission.INTERNET` khỏi APK).

---

## Tải cài đặt trực tiếp (1 chạm)

- **Bản phát hành mới nhất (`v2.0.0`)**: Tải trực tiếp **`app-debug.apk`** tại mục **Releases** của repository.

---

## Kiến trúc 8 Mô-đun Kỹ thuật (v2.0)

1. **Bộ não AI Offline (`OfflineAiEngine`)**:
   - Tích hợp **MediaPipe LLM Inference API** (`com.google.mediapipe:tasks-genai`), nạp model lượng tử hóa `.task` / `.bin` / `.litertlm` từ `Documents/Models/`.
   - **Bảo vệ Pin & Nhiệt độ (`DeviceHealthMonitor`)**: tự tạm ngưng model nặng khi pin `< 15%` hoặc máy nóng `>= 41°C`, chuyển mượt sang xử lý theo luật/mẫu.
2. **Đọc, Tự động trả lời & Tiện ích Thông báo (`NotificationReplyService`)**:
   - Phản hồi ngầm qua `RemoteInput` (bật/tắt từng app, Rule-based trước -> AI sau, Cooldown 30s, duyệt trước `[GỬI]` / `[BỎ QUA]`).
   - **Smart Relay cho Huawei Watch Fit SE**: tự tóm tắt tin nhắn dài thành 1–2 dòng ngắn (`< 60 ký tự`) đẩy ra kênh thông báo chuẩn hóa cho đồng hồ.
   - **Offline Parser (`OfflineNotificationParser`)**: tự quét thông báo bắt **mã vận đơn** (Shopee, Lazada, GHTK, GHN, J&T...), **OTP giao hàng**, và **lịch hẹn** lưu sang tab **Ghi chú nhanh** kèm nút **Copy** & **Thêm vào Lịch**.
3. **Điều khiển ứng dụng khác (`AgentAccessibilityService`)**:
   - Tối ưu riêng cho **Samsung One UI** (phân biệt cửa sổ chính với thanh overlay nền `spay`), nén cây `AccessibilityNodeInfo`, giới hạn cứng **timeout 15 giây** & số bước tối đa, tự động hóa gửi tin/gọi điện trên Zalo & Messenger.
4. **Hẹn giờ Gọi điện & Tin nhắn (`ScheduledTaskManager`)**:
   - Lưu **Room/SQLite** + `AlarmManager.setExactAndAllowWhileIdle` + `BootCompletedReceiver` (`BOOT_COMPLETED`).
   - Hỗ trợ `SIM_CALL`, `ZALO_CALL`, `MESSENGER_CALL`, `SMS_SEND` (tự chia `divideMessage`), `ZALO_SEND`, `MESSENGER_SEND`, đếm ngược trước 15 giây (`WakeLock` + `[THỰC HIỆN NGAY]` / `[HỦY]`) và `aiRewrite`.
5. **Context Triggers, Quick Tile, Bong bóng nổi & SMS Từ xa**:
   - **Quick Settings Tile (`AgentQuickTileService`)** kéo từ thanh trạng thái.
   - **Bong bóng nổi (`FloatingBubbleService`)** dịch/lưu từ vựng IPA, tóm tắt clipboard & đọc nhanh màn hình.
   - **Bluetooth TTS** đọc thông báo tiếng Việt khi đeo tai nghe; **Wi-Fi Nhà (`WifiHomeMonitor`)** tự tắt Auto-Reply & hiện bảng tóm tắt tin bỏ lỡ; **Focus Mode** (`20:00–22:00`); **SMS từ xa (`SmsRemoteReceiver`)** với `#PIN`, `#TOMTAT`, `#KILL` từ số tin cậy.
6. **Học Tiếng Anh giao tiếp Offline (`EnglishCoachModule`)**:
   - Chat **Roleplay** theo chủ đề + tự sửa lỗi ngữ pháp & gợi ý câu tự nhiên.
   - **Flashcard Từ vựng & Phiên âm IPA** lưu SQLite kèm Spaced Repetition (5 hộp nhớ).
   - **Luyện nghe & Phát âm**: `TextToSpeech` (`en-US` / `en-GB`, tốc độ `0.7x–1.2x`) + `SpeechRecognizer` chấm độ khớp phát âm.
   - **Nhắc lịch học tự động lúc `20:00`**: tự bật Focus Mode 2 tiếng và gửi 5 từ vựng ngẫu nhiên qua thông báo.
7. **Chốt bảo vệ an toàn (`SafetyGuard`)**:
   - Chặn cứng >65 ứng dụng ngân hàng, ví điện tử, tài chính Việt Nam (VPBank NEO, Techcombank, MB Bank, Vietcombank, BIDV, Agribank, ACB, TPBank, MoMo, ZaloPay, VNPay, ShopeePay, VNeID...) + blocklist tùy chỉnh.
   - Mặc định `DRY_RUN = true` + nút **Kill Switch** khẩn cấp trên màn hình chính và Persistent Notification.
8. **Giao diện 5 Tab chuyên nghiệp & GitHub Actions**:
   - 5 Tab: **Tổng quan**, **Lịch hẹn**, **Ghi chú**, **Tiếng Anh**, **Cài đặt** (Export/Import `.json` & tự dọn log cũ sau 7 ngày) + Adaptive App Icon Neural Shield mới.
   - CI [`.github/workflows/build.yml`](.github/workflows/build.yml) tự động chạy Unit Test, build Debug APK với Java 17 và xuất bản `app-debug.apk`.
