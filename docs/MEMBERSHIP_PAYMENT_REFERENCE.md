# Tra cứu kỹ thuật thanh toán hội viên

[Quay lại ví dụ mua gói Business](MEMBERSHIP_PAYMENT_SAGA.md)

## Theo dõi một giao dịch

Core dùng `homespace_core`, Payment dùng `homespace_payment` trên cùng máy chủ PostgreSQL. Mỗi service tự commit giao dịch của mình. Notification lưu thông báo trong MongoDB.

| Bước | Bên ghi dữ liệu | Kết quả |
|---|---|---|
| T1 | Core | Sau khi xác minh SePay hoặc ETH, tạo Saga theo cặp `provider + transaction_no`. |
| T2 | Payment | Gắn mã giao dịch với đơn. `RESERVED` chỉ giữ mã, không thu thêm tiền. |
| T3 | Core | Cấp quyền hoặc lập khoản cần hoàn. Ghi phiếu thu, outbox và tiến độ Saga trong cùng transaction. |
| T4 | Payment | Ghi `APPLIED` hoặc `REFUND_REQUIRED` theo lệnh HTTP từ Core. |
| T5 | Core | Ghi `COMPLETED` hoặc `REFUND_PENDING` sau phản hồi của Payment. |

Nếu Core chưa lưu T1, cần gửi lại IPN hợp lệ hoặc xác nhận ETH bằng mã giao dịch cũ. Trang quay về từ SePay không chứng minh đã thanh toán. Không yêu cầu khách trả thêm.

| Core | Payment thường thấy | Ý nghĩa và hành động |
|---|---|---|
| `VERIFIED` | Chưa có hoặc `RESERVED` | Đã xác minh. Core cần giữ mã giao dịch và hoàn thành T3. Không thu thêm tiền. |
| `ACTIVATED` | `RESERVED` hoặc `APPLIED` | Khách đã có quyền. Chỉ thử lại lệnh APPLIED. |
| `COMPLETED` | `APPLIED` | Kết thúc thành công. |
| `COMPENSATING` | `RESERVED` hoặc `REFUND_REQUIRED` | Core đã lập khoản cần hoàn. Chờ Payment ghi nhận nghĩa vụ hoàn. |
| `REFUND_PENDING` | `REFUND_REQUIRED` | Chờ người có thẩm quyền kiểm tra và thực hiện hoàn bên ngoài. |
| `REFUND_RECORDED` | `REFUND_REQUIRED` hoặc `REFUNDED` | Admin đã ghi nhận hoàn. Chỉ đồng bộ trạng thái, tuyệt đối không hoàn lần nữa. |
| `COMPENSATED` | `REFUNDED` | Hai service đã ghi nhận kết quả hoàn tiền. |

Core quét mỗi 15 giây, tối đa 20 Saga đến hạn. Thời gian chờ giữa các lần thử tăng từ 30 giây đến 15 phút. Sau 8 lỗi liên tiếp ở cùng bước, Admin có thể chọn **Thử lại bước đang chờ**.

## Kiểm tra thông báo

Sau T3, Core gửi sự kiện từ outbox qua Kafka, độc lập với T4 và T5. Khi gửi lại, Core giữ nguyên `eventId`. MongoDB chống trùng bằng cặp `recipientId + sourceEventId`.

- `sent_at` cho biết Core đã ghi nhận Kafka nhận sự kiện.
- `notification_stored_at` cho biết Core đã nhận xác nhận lưu thông báo từ Notification.
- `readAt` cho biết thông báo đã được đánh dấu đã đọc. Trạng thái email phải kiểm tra riêng.

Notification lưu `membershipAckDueAt` cùng thông báo. Cứ 5 giây, worker nhận tối đa 20 việc. Nếu mất phản hồi, việc đến hạn lại sau 30 giây. Core chỉ ghi mốc đầu tiên khớp mã sự kiện, đơn và người nhận.

## Cấu hình và thao tác Admin

### Chuẩn bị

- Dùng bộ dịch vụ thử nghiệm. Cần PostgreSQL, Kafka với topic `KAFKA_EVENTS_TOPIC` khớp giữa hai bên, topic lỗi `KAFKA_DLT_TOPIC`, MongoDB và Eureka. Bật `NOTIFICATION_OUTBOX_ENABLED=true` ở Core và `KAFKA_ENABLED=true` ở Notification. Core và Notification dùng chung `GATEWAY_INTERNAL_SECRET`. Không dùng khóa này thay `PAYMENT_INTERNAL_SECRET`.
- Khi cập nhật một hệ thống đang hoạt động, tránh để consumer cũ xử lý sự kiện mới. Cập nhật Payment, rồi Notification, Core và Admin trong cùng đợt trước khi mở thanh toán. Core cần hai cột nullable `notification_event_id` (duy nhất) và `notification_stored_at` trên `membership_payment_sagas`. MongoDB dùng trường tùy chọn `membershipAckDueAt` và chỉ mục thưa `membership_ack_due`. Bản ghi lịch sử không có mã liên kết sẽ không hiện trạng thái thông báo. Không cần xóa dữ liệu, tạo topic mới hoặc mở endpoint nội bộ qua Gateway.

### Thao tác

1. Khởi động Infra với hai database `homespace_core` và `homespace_payment`, sau đó chạy Payment và Core bản mới. Cả hai cần `JPA_DDL_AUTO=update` khi tạo bảng lần đầu. Kiểm tra cùng `PAYMENT_INTERNAL_SECRET` và đúng `PAYMENT_SERVICE_URL`. Payment chỉ mở trong mạng nội bộ.
2. Chạy Notification, kiểm tra kết nối Eureka và Kafka, mở Admin Portal. Đăng nhập tài khoản có vai trò ADMIN và quyền `MEMBERSHIP_SETTLEMENT_MANAGE`. Nếu phiên cũ chưa có quyền, kiểm tra phân quyền và đăng nhập lại.
3. Vào **Tổng quan → Giao dịch hội viên**. Chọn **Đã hoàn tất** sau một giao dịch thử thành công. Mở phiếu thu ở tài khoản chủ nhà và đối chiếu số lượt. Các bước trung gian có thể diễn ra quá nhanh để thấy trực tiếp.
4. Với một Saga đang chờ đồng bộ, bấm **Thử lại bước đang chờ**. Nút này chạy tiếp từ trạng thái lưu trong Core.
5. Với giao dịch **Chờ hoàn tiền**, đối chiếu mã giao dịch gốc, người nhận và giá trị thực tế trên cổng hoặc ví. Số tiền VND với ETH là giá trị đơn. Không dùng tỷ giá hiện tại để suy ra lượng ETH đã chuyển.
6. Chỉ sau khi hoàn đủ bên ngoài, chọn **Ghi nhận khoản đã hoàn**, nhập mã giao dịch hoàn và đánh dấu xác nhận. Core lưu người thực hiện, thời gian và mã hoàn. Payment xác nhận trạng thái cuối. Khi mất phản hồi, tải lại danh sách trước khi thao tác tiếp.

**Chỉ thử nghiệm bằng sandbox.** HomeSpace không tự chuyển tiền hoàn hoặc xác minh độc lập mã hoàn.

### API và dữ liệu để đối chiếu

| API | Mục đích |
|---|---|
| `POST /api/v1/membership/sepay/ipn` | SePay thông báo thanh toán |
| `POST /api/v1/membership/orders/{id}/eth/settle` | Chủ đơn xác nhận giao dịch ETH |
| `GET /api/v1/admin/membership-sagas?state=VERIFIED&page=0` | Danh sách theo trạng thái, mỗi trang 50 dòng |
| `POST /api/v1/admin/membership-sagas/{id}/retry` | Thử lại theo UUID Saga |
| `POST /api/v1/admin/membership-sagas/{id}/confirm-refund` | Ghi nhận hoàn ngoài hệ thống với JSON `{"reference":"ma-giao-dich-hoan"}` |
| `POST /internal/membership-notifications/stored` | Notification xác nhận đã lưu thông báo, chỉ cho phép gọi nội bộ có `X-Internal-Secret` |
| `POST /internal/v1/settlements` | Core gửi lệnh cho Payment, yêu cầu header nội bộ `X-Payment-Secret` |

Trên môi trường thử nghiệm, mở `homespace_core` để lấy `id` của Saga cần kiểm tra.

```sql
SELECT s.id, s.order_id, s.provider, s.amount_vnd, s.state AS core_state,
       s.attempts, s.next_attempt_at, s.updated_at,
       s.notification_event_id, s.notification_stored_at
FROM membership_payment_sagas s
ORDER BY s.updated_at DESC
LIMIT 20;
```

Mở `homespace_payment`, thay `MA_SAGA` bằng cùng `id` để đối chiếu trạng thái bên Payment.

```sql
SELECT id, order_id, provider, amount_vnd, state AS payment_state, updated_at
FROM provider_membership_settlements
WHERE id = 'MA_SAGA';
```

### Kiểm tra outbox trên `homespace_core`

Lấy `order_id` ở truy vấn trên, thay vào chuỗi bên dưới. Một đơn có thể có cả sự kiện kích hoạt và sự kiện nhận tiền dư. Đối chiếu theo `event_id` khi kiểm tra một lần phát lại.

```sql
SELECT order_id, event_id, topic, created_at, sent_at
FROM membership_notification_outbox
WHERE order_id = 'MA_DON_THU_NGHIEM'
ORDER BY id;
```

Nếu Saga đã `COMPLETED` nhưng `sent_at` vẫn trống kéo dài, kiểm tra cấu hình publisher, kết nối Kafka và log `Membership notification publish deferred`. Nếu đã có `sent_at`, tra `sourceEventId` tương ứng trong Notification. Không yêu cầu khách thanh toán lại khi thiếu thông báo.

Trong MongoDB thử nghiệm, dùng mã sự kiện đã lấy ở PostgreSQL để xem từng mốc mà không in nội dung thông báo.

```javascript
db.notifications.findOne(
  { sourceEventId: "MA_SU_KIEN_THU_NGHIEM" },
  { _id: 0, type: 1, createdAt: 1, membershipAckDueAt: 1, readAt: 1 }
)
```

Nếu chưa có document, kiểm tra consumer, độ trễ Kafka và topic lỗi. Nếu có `membershipAckDueAt` kéo dài, kiểm tra Eureka, kết nối đến Core và log `Membership notification storage receipt deferred`. Nếu mất trường chờ nhưng Core vẫn thiếu mốc, kiểm tra phiên bản consumer và đối chiếu ba mã trong phản hồi. Hiện chưa có công cụ tự phát lại sự kiện đã hết hạn lưu trên Kafka.

## Kiểm thử và đọc mã nguồn

Các test hữu ích khi bảo vệ nằm trong `MembershipNotificationPostgresTest`.

| Tên test | Điều có thể trình bày |
|---|---|
| `realPaymentHttpCanResumeAfterLostAckAndCompensate` | Core gọi JAR Payment qua HTTP. Mất phản hồi sau khi giữ mã, xử lý lại không cấp hai lần. Khoản trả dư đi đến COMPENSATED. |
| `lostFinalAckDoesNotRegrantOrReportFailedPurchase` | Mất phản hồi sau khi cấp quyền. Thử lại chỉ đồng bộ kết quả. |
| `exhaustedProviderRetriesStayRecoverableByAdmin` | Sau tám lỗi, worker dừng thử tự động. Admin có thể tiếp tục. |
| `secondPaymentRequiresManualRefundAndCannotRefundTwice` | Yêu cầu ghi nhận cùng mã hoàn được phát lại an toàn, từ chối đổi mã sau khi ghi nhận. |
| `concurrentVerifiedEthSettlementsCommitOnlyOneActivationAndOneNotice` | Hai yêu cầu ETH đồng thời dẫn tới một lần cấp quyền và ghi sự kiện. |
| `storageReceiptBelongsToOneSagaAndCannotChangeFinancialOutcome` | Hai giao dịch cùng đơn có hai phản hồi riêng. Sai người, sai đơn hoặc gửi trùng không thay đổi kết quả. |
| `failedOutboxWriteRollsBackActivationOrderAndNotice` | Ghi outbox lỗi làm T3 rollback cùng quyền lợi và trạng thái đơn. |
| `kafkaFailureKeepsImmutableOrderedEventsForRetry` | Kafka lỗi, sự kiện còn trong outbox để thử lại theo thứ tự. |
| `brokerAckBeforeDbFailureReplaysSameEvent` | Kafka đã nhận, cập nhật DB lỗi, lần gửi lại giữ nguyên sự kiện. |

Phía Notification có [test phát lại sự kiện hội viên](https://github.com/homespace-platform/hs-notification-service/blob/master/src/modules/notification-events/membership-notification.spec.ts) để kiểm tra hai kết quả khác nhau của cùng một đơn vẫn hiển thị riêng và phát lại cùng sự kiện không sinh thêm thông báo.

### Vị trí mã nguồn

Các liên kết sang Core, Notification và Admin mở mã nguồn trên nhánh `master` của từng repo.

- [Điều phối và phục hồi](https://github.com/homespace-platform/hs-core-api/blob/master/hs-billing-service/src/main/java/com/hs/payment/membership/MembershipSagaOrchestrator.java)
- [Trạng thái Saga và lịch thử lại](https://github.com/homespace-platform/hs-core-api/blob/master/hs-billing-service/src/main/java/com/hs/payment/membership/MembershipSaga.java)
- [Quyết định cấp quyền hay ghi khoản cần hoàn](https://github.com/homespace-platform/hs-core-api/blob/master/hs-billing-service/src/main/java/com/hs/payment/membership/MembershipPaymentApplier.java)
- [Test tích hợp Core và PostgreSQL](https://github.com/homespace-platform/hs-core-api/blob/master/hs-billing-service/src/test/java/com/hs/payment/membership/notification/MembershipNotificationPostgresTest.java)
- [Chống trùng khi tạo Saga](https://github.com/homespace-platform/hs-core-api/blob/master/hs-billing-service/src/main/java/com/hs/payment/membership/MembershipSagaRepository.java)
- [Ghi outbox cùng giao dịch](https://github.com/homespace-platform/hs-core-api/blob/master/hs-billing-service/src/main/java/com/hs/payment/membership/notification/MembershipNotificationWriter.java) và [gửi sang Kafka](https://github.com/homespace-platform/hs-core-api/blob/master/hs-billing-service/src/main/java/com/hs/payment/membership/notification/MembershipNotificationPublisher.java)
- [Xử lý lệnh tại Payment](../src/main/java/com/hs/payment/settlement/SettlementController.java) và [test PostgreSQL của Payment](../src/test/java/com/hs/payment/ProviderPostgresTest.java)
- [Consumer Kafka](https://github.com/homespace-platform/hs-notification-service/blob/master/src/modules/notification-events/notification-events.consumer.ts), [chỉ mục duy nhất](https://github.com/homespace-platform/hs-notification-service/blob/master/src/modules/notification/infrastructure/notification.schema.ts) và [xử lý thông báo trùng](https://github.com/homespace-platform/hs-notification-service/blob/master/src/modules/notification/infrastructure/mongo-notification.repository.ts)
- [Worker gửi xác nhận](https://github.com/homespace-platform/hs-notification-service/blob/master/src/modules/notification-delivery/membership-receipt.worker.ts) và [test MongoDB](https://github.com/homespace-platform/hs-notification-service/blob/master/src/modules/notification-delivery/membership-receipt.worker.spec.ts)
- [API nội bộ nhận xác nhận](https://github.com/homespace-platform/hs-core-api/blob/master/hs-api-service/src/main/java/com/hs/api/controller/internal/MembershipNotificationInternalController.java) và [màn hình Admin](https://github.com/homespace-platform/hs-admin-portal/blob/master/src/pages/dashboard/MembershipSettlements.tsx)

Chạy ở thư mục `hs-core-api` bằng PowerShell. Các test PostgreSQL chỉ bật khi có cấu hình thử nghiệm.

```powershell
.\mvnw.cmd -B -ntp -pl hs-api-service -am "-Dtest=Membership*Test,EthMembershipPaymentServiceTest,PaymentProviderClientTest,AdminPermissionSecurityTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

**Chỉ dùng database tạm, trống và tách biệt.** Test có `create-drop`. Tuyệt đối không trỏ test tới database vận hành. Nhóm Core cần `HS_TEST_PG_URL` với tên DB dạng `core_notification_rollout_test_saga`, `HS_TEST_PG_USER` và `HS_TEST_PG_PASSWORD`. Nhóm Payment có hướng dẫn riêng trong README repo đó.

Để chạy thêm ca `realPaymentHttpCanResumeAfterLostAckAndCompensate`, khởi động một Payment dành riêng cho test ở loopback, dùng DB tạm khác, các khóa giả và cấu hình thử nghiệm trong test. Đặt `HS_SAGA_TEST_PORT` ở tiến trình chạy Maven Core theo cổng Payment đó. Test gửi lệnh thật qua HTTP, cố ý bỏ phản hồi đầu tiên sau khi Payment commit, sau đó chạy lại và kiểm tra chỉ có một lần kích hoạt. Không sử dụng khóa hoặc địa chỉ thanh toán production.

Chạy ở thư mục `hs-notification-service` với MongoDB thử nghiệm riêng trên loopback. Test worker dùng MongoDB thật và giả lập phản hồi HTTP của Core. Nếu thiếu biến hoặc URI không trỏ vào 127.0.0.1 với cổng cụ thể, test này sẽ bỏ qua.

```powershell
$env:TEST_MONGODB_URI = "mongodb://127.0.0.1:27785/hs_saga_receipt_test"
npm test -- --runInBand membership-receipt.worker membership-notification notification-events.spec.ts
```
