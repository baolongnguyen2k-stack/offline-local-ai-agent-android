# Offline Local AI Agent for Android (100% On-Device Kotlin)

Ứng dụng **Android Native (Kotlin - UTF-8)** đóng vai trò **Local AI Agent tự động hóa thiết bị, chạy OFFLINE 100%** ngay trên điện thoại (không cần PC/server ngoài, loại bỏ hoàn toàn quyền `INTERNET` khỏi APK).

---

## Kiến trúc & Tính năng Cốt lõi

### 1. Bộ não AI Offline (`OfflineAiEngine`)
- Tích hợp **MediaPipe LLM Inference API** (`com.google.mediapipe:tasks-genai`) nạp trực tiếp file model lượng tử hóa nhẹ (`.task`, `.bin`, `.litertlm` như Gemma 2B / Gemma 3 1B-3B INT4) tại thư mục `Documents/Models/`.
- Tùy chỉnh `System Prompt` trực tiếp trên giao diện.
- **Bộ lọc bảo vệ Pin & Nhiệt độ (`DeviceHealthMonitor`)**: tự động tạm ngưng chạy model AI nặng khi **pin < 15%** hoặc **máy quá nóng (>= 41°C / Thermal SEVERE)** và chuyển mượt về xử lý theo luật/mẫu có sẵn.

### 2. Đọc & Tự động trả lời thông báo (`NotificationReplyService`)
- Trích xuất `packageName`, `title`, `text` và `RemoteInput` từ `Notification.Action` (kể cả `WearableExtender`) để phản hồi ngầm không cần mở app.
- Bật/tắt Auto-Reply riêng cho từng ứng dụng (**Zalo, Messenger, Google Messages/SMS, Samsung SMS, Telegram, WhatsApp, Viber...**).
- **Rule-based trước, AI sau**: xử lý nhanh các câu chào hỏi ngắn để tiết kiệm pin, chỉ gọi `OfflineAiEngine` khi cần hiểu ngữ cảnh.
- **Chống spam**: cơ chế `CooldownManager` mặc định **30 giây** / người gửi / cuộc trò chuyện.
- **Gom & tóm tắt nhóm chat dài** + **Duyệt trước (Human-in-the-loop)**: tùy chọn hiện thông báo có 2 nút **`[GỬI]`** và **`[BỎ QUA]`** (`ReplyApprovalReceiver`).

### 3. Điều khiển ứng dụng khác (`AgentAccessibilityService`)
- Mở app theo `packageName`, đọc cây `AccessibilityNodeInfo`, `CLICK` theo `text`/`viewId`/`contentDescription`/tọa độ, nhập chữ (`ACTION_SET_TEXT`), vuốt/cuộn (`dispatchGesture`), bấm `Back`/`Home`.
- **Nén/lọc `AccessibilityNodeInfo`**: loại bỏ hoàn toàn các node container rỗng vô nghĩa, chỉ giữ lại nút bấm (`BTN`), ô nhập (`INPUT`) và văn bản (`TXT`).
- **Giới hạn an toàn**: timeout tối đa **15 giây** và số bước tối đa (**8 bước**) cho mỗi chuỗi thao tác để tránh treo hoặc lặp vô hạn.

### 4. Hẹn giờ Gọi điện & Gửi tin nhắn (`ScheduledTaskManager`)
- Lưu trữ bền vững bằng **Room / SQLite** (`AgentDatabase`) + tự động đặt lại lịch khi khởi động lại máy qua `BootCompletedReceiver` (`BOOT_COMPLETED`).
- Kích hoạt chính xác bằng `AlarmManager.setExactAndAllowWhileIdle`.
- Hỗ trợ 6 loại tác vụ: `SIM_CALL`, `ZALO_CALL`, `MESSENGER_CALL`, `SMS_SEND`, `ZALO_SEND`, `MESSENGER_SEND`, chế độ lặp `ONCE` / `DAILY` / `WEEKLY` và tùy chọn `aiRewrite` (AI viết lại tự nhiên hơn trước 15 giây).
- **Trước giờ thực thi 15 giây**: đánh thức màn hình bằng `WakeLock` ngắn hạn, viết lại câu chữ (nếu bật `aiRewrite`) và hiện thông báo đếm ngược kèm 2 nút **`[THỰC HIỆN NGAY]`** và **`[HỦY]`**.
- `SIM_CALL` gọi qua `Intent.ACTION_CALL`; `SMS_SEND` gửi ngầm qua `SmsManager` (tự động chia nhỏ bằng `divideMessage` + `sendMultipartTextMessage` khi vượt quá 160 ký tự không dấu hoặc 70 ký tự tiếng Việt có dấu); nhóm `ZALO_*` / `MESSENGER_*` kiểm tra `KeyguardManager.isKeyguardLocked` trước khi tự động hóa.

### 5. Lớp bảo vệ an toàn (`SafetyGuard` - BẮT BUỘC)
- **Hardcoded Blocklist** chặn cứng >65 package ứng dụng ngân hàng, ví điện tử, chứng khoán & định danh tại Việt Nam (**VPBank NEO, Techcombank, MB Bank, Vietcombank, BIDV, Agribank, ACB, TPBank, MoMo, ZaloPay, VNPay, ShopeePay, Viettel Money, VNeID...**) + cho phép người dùng tự thêm `packageName`.
- **Mặc định `DRY_RUN = true`**: chỉ ghi log chi tiết hành động/nội dung dự định làm ra màn hình app, không gửi tin/gọi/bấm thật cho đến khi người dùng gạt tắt.
- **Kill Switch khẩn cấp**: nút dừng ngay trên giao diện chính và trên **Persistent Notification** (`AgentMonitorService` + `KillSwitchReceiver`).

### 6. Giao diện 4 Tab (Jetpack Compose Material 3) & CI/CD
1. **Tổng quan (Dashboard)**: cấp nhanh 5 quyền (`Notification Access`, `Accessibility`, `Alarms & Reminders`, `CALL_PHONE`, `SEND_SMS`), công tắc `DRY_RUN`, nút `Kill Switch`, khung Live Logs.
2. **Lịch hẹn**: danh sách chung Gọi điện & Tin nhắn, bộ lọc nhanh (*Tất cả / Gọi điện / Tin nhắn*), Bật/Tắt, Thêm/Sửa/Xóa và Lịch sử đã chạy.
3. **Auto-Reply & AI**: chọn file model trong `Documents/Models/`, sửa `System Prompt`, bật/tắt từng app, Rule-first, gom nhóm chat và duyệt trước Human-in-the-loop.
4. **Cài đặt & An toàn**: quản lý `Blocklist`, **Export/Import cấu hình `.json`**, tự dọn dẹp log cũ sau **7 ngày**.

---

## Build tự động với GitHub Actions

Workflow [`.github/workflows/build.yml`](.github/workflows/build.yml) tự động chạy với **Java 17 (Temurin)** mỗi khi push lên nhánh `main`:
1. Chạy toàn bộ Unit Test (`./gradlew testDebugUnitTest`).
2. Build Debug APK (`./gradlew assembleDebug`).
3. Xác minh Merged `AndroidManifest.xml` **không chứa quyền `android.permission.INTERNET`**.
4. Upload artifact tên **`app-debug.apk`**.
