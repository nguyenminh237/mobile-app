# Dữ liệu mẫu trên máy dev

Sau khi kéo code, chạy backend với MySQL local để Flyway tạo các bảng.

```powershell
cd backend_app
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\start-local.ps1 -Port 8081
```

Đăng ký một tài khoản demo trong app. Nếu app yêu cầu tạo ví đầu tiên, có thể tạo ví `Tiền mặt` và để lịch sử giao dịch trống. Giữ backend chạy và mở PowerShell khác ở thư mục `backend_app`. Thay email trong lệnh bằng email vừa đăng ký.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\seed-demo.ps1 -Email "finance-demo@example.test"
```

Script nạp ví BIDV, MBBank, Tiền mặt và Tiết kiệm, cùng giao dịch thu chi, chuyển tiền, ngân sách, mục tiêu tiết kiệm và khoản chi định kỳ. Ngày giao dịch trải từ tháng hiện tại về hai tháng trước, theo giờ Việt Nam. Mở lại app để tải dữ liệu.

Script dùng MySQL của Docker Compose trong thư mục này. Ví trùng tên có đúng loại và còn mở sẽ được dùng lại. Tài khoản đã có giao dịch, chuyển tiền, ngân sách, mục tiêu hoặc khoản chi định kỳ sẽ được bỏ qua khi chạy lại. Mỗi dev tự đăng ký tài khoản và dùng cấu hình `.env` local của mình.
