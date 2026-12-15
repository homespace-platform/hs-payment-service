<div align="center">

# HomeSpace Payment Service

**Thanh toán gói hội viên và lượt đăng tin của chủ nhà qua SePay và Ethereum Sepolia.**

[English](README.md) · **Tiếng Việt**

[![Build](https://github.com/homespace-platform/hs-payment-service/actions/workflows/publish-image.yml/badge.svg?branch=master)](https://github.com/homespace-platform/hs-payment-service/actions/workflows/publish-image.yml)
![Java 21](https://img.shields.io/badge/Java-21-2563eb?style=flat-square)
![Spring Boot 4.1](https://img.shields.io/badge/Spring_Boot-4.1-2563eb?style=flat-square)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-2563eb?style=flat-square)
![Web3j](https://img.shields.io/badge/Web3j-4.14-2563eb?style=flat-square)

[Ví dụ mua gói Business](docs/MEMBERSHIP_PAYMENT_SAGA.md) · [Sơ đồ bảo vệ](docs/MEMBERSHIP_PAYMENT_PRESENTATION.md) · [Tra cứu kỹ thuật](docs/MEMBERSHIP_PAYMENT_REFERENCE.md)

</div>

## Kiến trúc

[Core API](https://github.com/homespace-platform/hs-core-api) gọi Payment qua HTTP nội bộ để ký yêu cầu, xác minh giao dịch và đồng bộ kết quả. Core quản lý giá, đơn hàng, lượt đăng và phiếu thu. Tiền thuê và tiền cọc giữa chủ nhà với người thuê vẫn do Core xử lý.

```mermaid
flowchart LR
    S["SePay"] -->|"IPN via Gateway"| C["Core API"]
    C <-->|"HTTP · 8086"| P["Payment Service"]
    P <-->|"JSON-RPC"| E["Ethereum Sepolia"]
    P --> D[("homespace_payment")]
    C --> B[("homespace_core")]
    C -->|"Outbox"| K["Kafka"]
    K --> N["Notification"]
    N -.->|"ACK"| C
    classDef service fill:#1d4ed8,stroke:#1e40af,color:#fff
    class P service
```

| Tích hợp | Payment Service | Core API |
|---|---|---|
| SePay | Ký biểu mẫu và kiểm tra khóa IPN | Nhận IPN qua Gateway, kiểm tra đơn, trạng thái, loại tiền và số tiền |
| Ethereum Sepolia | Xác minh ví, ký báo giá và kiểm tra giao dịch trên blockchain | Lưu báo giá và ghi mã giao dịch khi cấp lượt |
| Saga | Gắn một giao dịch với đúng đơn và Saga | Điều phối kích hoạt, thử lại và ghi nhận hoàn tiền |

## Chạy trên máy phát triển

Chuẩn bị **JDK 21** và PostgreSQL có database `homespace_payment`. Chạy PowerShell tại thư mục gốc của repo. Dự án đã có Maven Wrapper.

```powershell
if (!(Test-Path -LiteralPath .env)) { Copy-Item -LiteralPath .env.example -Destination .env }
```

Điền `.env` theo [mẫu cấu hình](.env.example) bằng thông tin thử nghiệm. Đặt `JPA_DDL_AUTO=update` để tạo bảng lần đầu. Core và Payment dùng chung `PAYMENT_INTERNAL_SECRET` ngẫu nhiên dài ít nhất 32 ký tự. Trong Core, đặt `PAYMENT_SERVICE_URL=http://127.0.0.1:8086`.

```powershell
.\mvnw.cmd verify
.\mvnw.cmd spring-boot:run
```

Mở terminal thứ hai và chạy `Invoke-RestMethod http://127.0.0.1:8086/health`. Kết quả `UP` cho biết ứng dụng đang chạy. Endpoint này không kiểm tra SePay hay kết nối blockchain.

## API nội bộ và luồng thanh toán

Mọi lệnh POST nội bộ đều cần header `X-Payment-Secret`. SePay vẫn gửi IPN đến `/api/v1/membership/sepay/ipn` qua Gateway.

| Đường dẫn POST nội bộ | Công việc |
|---|---|
| `/internal/v1/sepay/checkout` · `/internal/v1/sepay/authenticate` | Ký biểu mẫu hoặc kiểm tra `X-Secret-Key` từ SePay |
| `/internal/v1/eth/challenge` · `/internal/v1/eth/quote` | Yêu cầu chữ ký ví và cấp báo giá đã ký |
| `/internal/v1/eth/verify` · `/internal/v1/eth/finalized-unpaid` | Xác minh giao dịch hoặc xác nhận báo giá đã kết thúc mà chưa được thanh toán |
| [`/internal/v1/settlements`](src/main/java/com/hs/payment/settlement/SettlementController.java) | Ghi nhận chuyển trạng thái bên dưới |

- **Kích hoạt** · `RESERVED → APPLIED`
- **Bù trừ** · `RESERVED → REFUND_REQUIRED → REFUNDED`. Admin hoàn tiền bên ngoài rồi xác nhận trên HomeSpace.

Gửi lại lệnh khớp với trạng thái hiện tại, các mã định danh và số tiền sẽ trả về cùng kết quả. Lệnh sai liên kết hoặc lùi trạng thái nhận HTTP 409. Nếu mã xác thực ví đã dùng, hãy ký lại yêu cầu mới. Nếu đã gửi ETH, dùng mã giao dịch cũ để xác minh lại.

Payment quản lý `membership_eth_wallet_challenges` và `provider_membership_settlements` trong `homespace_payment`. Core quản lý `membership_eth_quotes` trong `homespace_core`. Hai database cùng chạy trên một máy chủ PostgreSQL.

## Kiểm thử tích hợp

Mặc định Maven chạy các test offline. Để chạy thêm [ProviderPostgresTest](src/test/java/com/hs/payment/ProviderPostgresTest.java), tạo database **tạm, trống** tên `provider_test` trên loopback, tài khoản `postgres`, mật khẩu `local-test`. Hibernate dùng `create-drop` nên chỉ dùng database dành riêng cho test.

```powershell
$env:HS_PROVIDER_TEST_URL = 'jdbc:postgresql://127.0.0.1:55491/provider_test'
try { .\mvnw.cmd verify } finally { Remove-Item Env:HS_PROVIDER_TEST_URL }
```

## Triển khai trên Dokploy

1. [GitHub Actions](.github/workflows/publish-image.yml) dùng [Dockerfile](Dockerfile), `DOCKERHUB_USERNAME` và `DOCKERHUB_TOKEN` để xuất bản image. Đặt `PAYMENT_IMAGE` thành `nvminh162/hs-payment-service` kèm tag SHA của commit.
2. Nạp [Compose production](compose.production.yml) và biến môi trường từ `.env.prod` vào Dokploy. Giữ cổng 8086 trong `hs-network`. Core gọi `http://hs-payment-service:8086` qua DNS Docker. Không cần domain công khai hay đăng ký Eureka.
3. Chuyển 5 biến `PAYMENT_SEPAY_*` và 4 biến `PAYMENT_ETH_*` sang Payment. Giữ khóa ký được hợp đồng Sepolia cho phép. Các biến `CONTRACT_DOCUMENT_REGISTRY_*` vẫn ở Core. Không đưa file chứa khóa lên Git.
4. Chạy Payment và Notification trước khi cập nhật Core. Lần đầu dùng `update` với quyền tạo bảng. Có thể dùng `validate` khi bảng đã khớp entity. Giữ mã xác thực ví còn hạn khi chuyển database.
5. Khi cần quay lại, kiểm tra các Saga đang xử lý. Khôi phục image Core cũ, Compose và cấu hình cũ trước khi dừng Payment. Giữ nguyên các đơn đang chờ và dữ liệu giao dịch.
