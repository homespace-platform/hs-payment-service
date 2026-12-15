# Chủ nhà mua gói Business thì hệ thống làm gì?

**Core cấp lượt ngay sau khi xác minh và ghi nhận thanh toán thành công.** Nếu thông báo đến muộn, chủ nhà vẫn dùng được gói.

## Một lần thanh toán qua SePay

```text
Chủ nhà thanh toán
        ↓
Core và Payment kiểm tra giao dịch
        ↓
Core cấp lượt, ghi phiếu thu và lưu thông báo cần gửi
        ├── Qua HTTP  → Payment ghi nhận đã áp dụng khoản tiền
        └── Qua Kafka → Notification lưu thông báo rồi báo lại Core
```

Hai nhánh cuối chạy độc lập. Với ETH, Payment kiểm tra giao dịch trên blockchain. Các bước sau giống SePay.

## Nếu có lỗi thì sao?

| Tình huống | HomeSpace xử lý thế nào? |
|---|---|
| Payment đã ghi nhận nhưng Core mất kết nối | **Saga** giúp Core nhớ đã làm đến đâu để thử lại đúng bước. |
| Kafka đang tắt | **Outbox** lưu việc cần gửi cùng lúc với việc cấp lượt. Khi Kafka chạy lại, Core gửi tiếp. |
| SePay báo hai lần cùng một mã giao dịch | **Idempotency** giúp hệ thống nhận ra giao dịch cũ và chỉ cấp lượt một lần. |
| Chủ nhà thực sự trả hai lần cho cùng đơn | Hai mã giao dịch khác nhau. Core cấp gói một lần và ghi khoản dư cần hoàn. Admin hoàn tiền bên ngoài rồi xác nhận trên HomeSpace. Đây là bước **bù trừ** của Saga. |

## Demo trước hội đồng

Trên môi trường thử, tạm dừng Notification rồi mua gói qua SePay sandbox. Mở **Admin → Tổng quan → Giao dịch hội viên**.

- **Đã hoàn tất** nghĩa là Core và Payment đã thống nhất kết quả thanh toán.
- **Chờ xác nhận lưu trong ứng dụng** nghĩa là Core chưa nhận phản hồi từ Notification.

Bật lại Notification, đợi vài giây rồi bấm **Làm mới**. Kiểm tra thông báo xuất hiện trong ứng dụng và số lượt vẫn giữ nguyên.

[Sơ đồ và lời thoại bảo vệ](MEMBERSHIP_PAYMENT_PRESENTATION.md) · [Tra cứu kỹ thuật, cấu hình, SQL và kiểm thử](MEMBERSHIP_PAYMENT_REFERENCE.md)
