# HomeSpace xử lý một lần mua gói Business như thế nào?

**Ví dụ trình bày trước hội đồng** · Chủ nhà mua gói Business giá 349.000 đồng qua SePay. Nếu Kafka tạm ngừng, chủ nhà có dùng được gói không?

## Khi cấp gói thành công

```mermaid
sequenceDiagram
    actor U as Chủ nhà
    participant C as Core API
    participant P as Payment Service
    participant S as SePay
    participant K as Kafka
    participant N as Notification Service

    U->>C: Chọn gói Business
    C->>C: Tạo đơn chờ thanh toán
    C->>P: Yêu cầu ký biểu mẫu SePay
    P-->>C: Trả biểu mẫu đã ký
    C-->>U: Mở trang thanh toán
    U->>S: Thanh toán 349.000 đồng
    S->>C: Báo kết quả qua Gateway
    C->>P: Xác thực thông báo của SePay
    P-->>C: Hợp lệ
    C->>C: Kiểm tra đơn và số tiền, lưu tiến độ Saga
    C->>P: Gắn mã giao dịch với đơn
    P-->>C: Đã ghi nhận
    rect rgb(226, 244, 233)
        Note over C,P: Một giao dịch PostgreSQL tại Core
        C->>C: Cấp lượt, ghi phiếu thu và lưu sự kiện vào Outbox
    end
    par Đồng bộ thanh toán
        C->>P: Báo đã cấp gói qua HTTP
        P-->>C: Đã đồng bộ
    and Gửi thông báo
        C->>K: Đọc Outbox và gửi sự kiện kích hoạt
        K->>N: Chuyển sự kiện
        N->>N: Lưu thông báo vào MongoDB
        N-->>C: Xác nhận đã lưu qua HTTP
    end
```

**Có.** Khi Core lưu thành công phần tô xanh, chủ nhà đã có lượt đăng. Hai nhánh bên dưới chạy độc lập. Nếu Kafka tạm ngừng, thông báo sẽ đến sau.

## Rollback xảy ra ở đâu?

```mermaid
flowchart TD
    A["Đã nhận tiền, Payment đã ghi RESERVED"] --> B{"Core xử lý cấp gói"}
    B -->|Lỗi ghi Outbox trước khi commit| C["Rollback tại Core<br/>Hủy các thay đổi của lần cấp gói này"]
    C --> D["Saga vẫn ở VERIFIED<br/>Thử lại cùng mã giao dịch"]
    B -->|Không đủ điều kiện nâng gói| E["COMPENSATING<br/>Ghi khoản cần hoàn"]
    E --> F["Payment ghi REFUND_REQUIRED<br/>Core chuyển sang REFUND_PENDING"]
    F --> G["Admin hoàn tiền bên ngoài<br/>rồi nhập mã hoàn vào HomeSpace"]
    G --> H["Core ghi REFUND_RECORDED<br/>Payment xác nhận REFUNDED"]
    H --> I["Core kết thúc ở COMPENSATED"]
    B -->|Đã cấp gói nhưng mất phản hồi cuối| J["Giữ gói đã cấp<br/>Chỉ thử lại bước đồng bộ với Payment"]
```

**Rollback tại Core** chỉ hủy thay đổi chưa commit. Tiền khách đã chuyển và bản ghi Payment vẫn còn. Nếu lỗi kỹ thuật lặp lại 8 lần ở một bước, Core dừng tự thử để Admin kiểm tra.

**Bù trừ của Saga** xử lý khoản tiền đã nhận khi không thể cấp gói. Ví dụ, gói cũ hết hạn trước lúc Core xử lý nâng cấp. HomeSpace tự lập khoản cần hoàn, còn **Admin thực hiện chuyển tiền**. Nếu mất kết nối sau khi ghi mã hoàn, Core chỉ gửi lại kết quả cho Payment.

## Lời thoại khoảng một phút

> Giả sử chủ nhà mua gói Business. Sau khi SePay báo kết quả, Core phối hợp với Payment để xác minh giao dịch. Từ đây, nhóm em áp dụng ba cơ chế.
>
> Thứ nhất, **Saga**. Core lưu tiến độ từng bước. Nếu ghi dữ liệu lỗi, Core hoàn tác bước đang làm rồi thử lại. Nhưng tiền khách đã chuyển nằm ngoài giao dịch của Core. Nếu không đủ điều kiện cấp gói, Saga chuyển sang bù trừ. Hệ thống lập khoản cần hoàn, Admin chuyển tiền lại cho khách rồi xác nhận.
>
> Thứ hai, **Transactional Outbox**. Ở phần tô xanh, Core cấp lượt, ghi phiếu thu và lưu sự kiện trong cùng một giao dịch. Nếu Kafka tạm ngừng, chủ nhà vẫn dùng được gói. Khi Kafka hoạt động lại, Core gửi tiếp sự kiện.
>
> Cuối cùng, **Idempotency**. Nếu SePay báo cùng một giao dịch hai lần, Core chỉ cấp gói một lần. Nếu Kafka gửi lại cùng sự kiện, Notification cũng chỉ lưu một thông báo cho chủ nhà.

## Khi hội đồng hỏi thêm

| Câu hỏi | Cách trả lời |
|---|---|
| Nếu khách thực sự trả tiền hai lần? | Hai mã giao dịch khác nhau. Core cấp gói một lần và ghi khoản dư cần hoàn. Admin hoàn tiền bên ngoài rồi xác nhận trên HomeSpace. |
| Cả ba service có cùng quyết định thanh toán? | Core điều phối Saga tài chính với Payment. Notification lưu thông báo và báo lại Core. Lỗi gửi thông báo không thu hồi lượt. |
| Core và Payment có database riêng chưa? | Có. Core dùng `homespace_core`, Payment dùng `homespace_payment` trên cùng một máy chủ PostgreSQL. Mỗi bên tự commit giao dịch của mình. Notification dùng MongoDB. |

[Kịch bản demo trên Admin](MEMBERSHIP_PAYMENT_SAGA.md) · [Tra cứu mã nguồn và kiểm thử](MEMBERSHIP_PAYMENT_REFERENCE.md)
