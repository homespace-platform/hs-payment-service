# HomeSpace Payment Service

Ứng dụng Spring Boot 4.1.0, Java 21. Core gọi trực tiếp service này qua HTTP trên cổng nội bộ 8086. Web, Mobile, Gateway và địa chỉ IPN hiện tại giữ nguyên.

## Phạm vi dữ liệu

| Nơi xử lý | Công việc |
|---|---|
| Payment | Tạo form SePay, kiểm tra khóa IPN, xác thực ví, lấy tỷ giá, ký báo giá ETH Sepolia, kiểm tra giao dịch và điều kiện hủy |
| Core | Kiểm tra chủ đơn, số tiền và nội dung IPN, khóa đơn, lưu báo giá, xác nhận giao dịch, xử lý thanh toán lặp hoặc muộn, cấp lượt, lưu phiếu thu và sự kiện thông báo |

Payment quản lý hai bảng riêng `membership_eth_wallet_challenges` và `provider_membership_settlements`. Hai trường membership_order_id và payer_id là mã tham chiếu. Bảng membership_eth_quotes vẫn do Core quản lý để ghi transaction hash và cấp lượt trong cùng giao dịch PostgreSQL. Core chỉ trả chữ ký báo giá cho người dùng sau khi lưu thành công.

Nếu kết nối gián đoạn sau khi dùng mã xác thực ví, hãy yêu cầu ký xác thực ví lại. Với giao dịch đã gửi lên blockchain, hãy thử xác nhận lại bằng mã giao dịch cũ và kiểm tra trạng thái đơn trước khi thanh toán thêm.

## Saga hội viên

Core gửi lệnh đến `POST /internal/v1/settlements` sau khi xác minh giao dịch. Payment giữ mã giao dịch cho một đơn ở trạng thái `RESERVED`. Khi Core cấp quyền, Payment ghi `APPLIED`. Nếu Core phát hiện cần hoàn, Payment ghi `REFUND_REQUIRED` và chỉ nhận `REFUNDED` sau khi Admin xác nhận đã hoàn ngoài hệ thống. Gửi lặp cùng lệnh trả về cùng kết quả. Lệnh sai liên kết hoặc chuyển trạng thái ngược bị từ chối.

Xem [Saga, Transactional Outbox và Idempotency trong thanh toán hội viên](docs/MEMBERSHIP_PAYMENT_SAGA.md) để đọc sơ đồ, cách demo và hướng xử lý lỗi. Triển khai Payment và Notification trước khi cập nhật Core. Sau khi lưu thông báo, Notification báo lại Core để Admin kiểm tra riêng kết quả tài chính và trạng thái thông báo trong ứng dụng.

## Chạy local

1. Dùng database PostgreSQL `homespace_core` đã được Infra khởi tạo. Với `JPA_DDL_AUTO=update`, Payment tự tạo hai bảng trên nếu chưa có.
2. Điền biến trong .env theo .env.example. Chỉ dùng thông tin thử nghiệm trên máy phát triển. PAYMENT_INTERNAL_SECRET phải trùng với Core và có ít nhất 32 ký tự ngẫu nhiên. Core local đặt PAYMENT_SERVICE_URL=http://127.0.0.1:8086.
3. Chạy các lệnh PowerShell từ thư mục service.

~~~powershell
.\mvnw.cmd verify
.\mvnw.cmd spring-boot:run
~~~

GET /health kiểm tra ứng dụng đang chạy. Endpoint này không thử SePay, ví hay RPC. Các endpoint POST /internal/v1/* cần X-Payment-Secret.

## Kiểm thử

Maven chạy bộ test offline. Để chạy thêm ProviderPostgresTest, dùng database tạm trống riêng tên provider_test trên 127.0.0.1, tài khoản postgres và mật khẩu local-test. Chỉ dùng cho kiểm thử vì test dùng create-drop. RPC, ví và giá đều được mô phỏng hoặc dùng khóa giả.

~~~powershell
$env:HS_PROVIDER_TEST_URL = 'jdbc:postgresql://127.0.0.1:55491/provider_test'
.\mvnw.cmd verify
Remove-Item Env:HS_PROVIDER_TEST_URL
~~~

## Dokploy

- Build image bằng Dockerfile hoặc workflow publish-image.yml với DOCKERHUB_USERNAME và DOCKERHUB_TOKEN. Chọn tag theo commit cho production.
- Tạo Compose từ compose.production.yml và nạp .env.prod, trên mạng hs-network. Không publish cổng, không tạo domain. Cấu hình dùng DNS Docker trực tiếp, không cần đăng ký Eureka.
- Đặt `JPA_DDL_AUTO=update` trong môi trường Payment. Tài khoản PostgreSQL cần quyền tạo bảng trong schema khi khởi tạo, sau đó cần quyền đọc và ghi cả hai bảng của Payment. Có thể dùng `validate` nếu bảng đã tồn tại và khớp với entity. Khi chuyển database, giữ các mã xác thực còn hạn.
- Chuyển 5 biến PAYMENT_SEPAY_* và 4 biến PAYMENT_ETH_* từ cấu hình Core cũ. Giữ nguyên khóa ký đang được hợp đồng Sepolia cho phép. Các biến CONTRACT_DOCUMENT_REGISTRY_* vẫn ở Core. Không đưa file chứa khóa vào Git.
- Chạy Payment trước rồi nâng Core với PAYMENT_SERVICE_URL=http://hs-payment-service:8086 và khóa nội bộ trùng nhau. IPN SePay vẫn gọi /api/v1/membership/sepay/ipn qua Gateway.
- Nếu phải quay lại, phục hồi image Core cũ, Compose và biến cũ trước khi dừng Payment. Giữ nguyên dữ liệu và các đơn đang chờ.
