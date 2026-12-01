# Bài làm CinemaBox – Database + Backend

Họ tên: Trần Võ Hữu Tài
Mã sinh viên: N24DTCN074
Lớp: HCM-KS24-CNTT1

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/movies/{id}/showtimes
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Trừ ghế bằng một câu UPDATE có điều kiện: `UPDATE showtimes SET available_seats = available_seats - :quantity WHERE id = :id AND available_seats >= :quantity` (`ShowtimeRepository.decreaseSeats`). Cơ sở dữ liệu kiểm tra và trừ ghế trong cùng một thao tác nguyên tử, đồng thời khoá dòng suất chiếu đến khi transaction kết thúc; nếu không có dòng nào được cập nhật thì trả 409 NOT_ENOUGH_SEATS. Toàn bộ `BookingService.create` chạy trong một transaction (giữ khoá cả lúc gọi cổng thanh toán), nên request đến sau luôn thấy số ghế thật và không bị từ chối nhầm khi suất còn ghế; thêm `CHECK (available_seats >= 0)` trong schema.sql làm lớp bảo vệ thứ hai. Kiểm chứng: test `manyConcurrentBookings_neverOversell` và `concurrentBookingsMixedWithDeclinedPayments_keepDataCorrect`, chạy `./gradlew test` 5 lần liên tiếp đều xanh; chạy ứng dụng thật, gửi 200 request đồng thời vào suất 100 ghế: đúng 100 lần 201, 100 lần 409, còn 0 ghế, không có lỗi 500.

### Cách bạn hoàn tác khi thanh toán lỗi

Trừ ghế, gọi `PaymentGateway.charge` và lưu vé nằm trong cùng một transaction (`@Transactional` trên `BookingService.create`). Khi cổng thanh toán từ chối, `PaymentFailedException` (là RuntimeException) bay ra khỏi phương thức nên Spring rollback toàn bộ transaction: số ghế đã trừ được trả lại, vé chưa được lưu. `GlobalExceptionHandler` đổi exception này thành 402 PAYMENT_FAILED. Kiểm chứng: test `paymentDeclined_returns402_andRollsBackData` (5 vé × 250.000 = 1.250.000, vượt hạn mức 1.000.000: trả 402, ghế vẫn là 10, không có vé CONFIRMED nào); gọi thử trên ứng dụng: suất 14 có 40 ghế trước request bị từ chối, sau đó vẫn 40 ghế.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp `BookingApiTest` (src/test/java/vn/rikkei/cinemabox/BookingApiTest.java), gọi API thật qua HTTP (`@SpringBootTest` với cổng ngẫu nhiên). Mỗi test tự tạo phim, phòng, suất chiếu và khách hàng riêng bằng JdbcTemplate, nên không phụ thuộc data.sql và không phụ thuộc thứ tự chạy.

| Tên test | Kiểm tra điều gì |
|---|---|
| `paymentDeclined_returns402_andRollsBackData` | Thanh toán bị từ chối: trả 402 PAYMENT_FAILED, số ghế giữ nguyên, không có vé CONFIRMED (hoàn tác dữ liệu) |
| `successfulBooking_returns201_andDecreasesSeats` | Đặt thành công: 201, totalAmount = giá × số vé, status CONFIRMED, có paymentRef dạng PAY-..., ghế bị trừ đúng |
| `goldCustomer_gets5PercentDiscount_roundedDown` | Khách GOLD giảm 5% và làm tròn xuống: 1 vé giá 33.333 ra 31.666 |
| `invalidBody_returns400` | quantity = 0, quantity = 6, body thiếu trường: 400 VALIDATION_FAILED, ghế không đổi |
| `unknownCustomerOrShowtime_returns404` | Khách hoặc suất chiếu không tồn tại: 404, ghế không đổi |
| `notEnoughSeats_returns409_andChangesNothing` | Suất còn 2 ghế mà đặt 3: 409 NOT_ENOUGH_SEATS, ghế và vé không đổi |
| `manyConcurrentBookings_neverOversell` | 30 luồng cùng đặt 1 vé vào suất 10 ghế: đúng 10 lần 201 và 20 lần 409, còn 0 ghế, tổng vé CONFIRMED là 10, vé nào cũng có paymentRef |
| `concurrentBookingsMixedWithDeclinedPayments_keepDataCorrect` | 9 luồng đặt cùng lúc vào suất 6 ghế giá 250.000: 6 request 1 vé hợp lệ đều phải 201; 3 request 5 vé (vượt hạn mức) chỉ được 402 hoặc 409, không bao giờ 201; còn 0 ghế, tổng vé CONFIRMED là 6, vé nào cũng có paymentRef |

### Nhật ký dùng AI

**Prompt đã dùng**

Prompt 1 – Cài đặt API đặt vé:

```text
Đọc Mục 4.3 của đề (đã dán ở trên) và mã nguồn hiện tại của dự án CinemaBox (Spring Boot 3, H2 chế độ MySQL).
Làm API POST /api/bookings trong gói booking, theo đúng cách tổ chức của gói movie và customer:
controller -> service -> repository, trả DTO, không trả entity.

Nghiệp vụ bắt buộc:
1. Body gồm customerId, showtimeId, quantity. Cả 3 bắt buộc, quantity từ 1 đến 5. Sai thì trả 400 VALIDATION_FAILED có details.
2. Khách hoặc suất chiếu không tồn tại: 404 NOT_FOUND.
3. totalAmount = giá vé x số vé. Khách GOLD giảm 5%, làm tròn xuống tới đồng, tính bằng số nguyên, không dùng double.
4. Chống bán vượt ghế bằng một câu UPDATE có điều kiện available_seats >= quantity. Không cập nhật được dòng nào thì trả 409 NOT_ENOUGH_SEATS và không thay đổi dữ liệu nào.
5. Gọi PaymentGateway.charge(customerId, totalAmount) bên ngoài transaction đang giữ ghế.
   Thành công: lưu vé CONFIRMED có payment_ref là mã trả về, trả 201 đúng body mẫu của đề.
   Bị từ chối (PaymentFailedException): cộng trả lại số ghế đã trừ, không lưu vé CONFIRMED, trả 402 PAYMENT_FAILED.
6. Thêm CHECK (available_seats >= 0) cho bảng showtimes trong schema.sql. Chỉ thêm ràng buộc, không đổi tên, không xoá bảng hay cột.
7. (Tuỳ chọn) POST /api/bookings/{id}/cancel theo Mục 4.3.4a.

Ràng buộc:
- Không sửa FakePaymentGateway, PaymentGateway, TuKiemTraTest, build.gradle. Không đổi đường dẫn, tên trường JSON, mã lỗi đề quy định.
- Mọi lỗi trả đúng định dạng ApiError qua GlobalExceptionHandler. Đầu vào sai không được trả 500.
- Viết code đơn giản để sinh viên mới học Spring Boot đọc hiểu được. Không thêm comment.
- Không commit, không push.

Làm xong thì build, chạy ./gradlew test, chạy ứng dụng và gọi thử các trường hợp 201, 400, 404, 409, 402. Báo cáo kết quả thật.
```

Prompt 2 – Test tự động và kiểm chứng:

```text
Viết test JUnit 5 cho API đặt vé trong src/test/java, ở file khác TuKiemTraTest. Chỉ viết test đúng với yêu cầu ở Mục 4.3:
1. Thanh toán bị từ chối thì dữ liệu được hoàn tác: trả 402, available_seats không đổi, không có vé CONFIRMED mới (bắt buộc theo 4.3.3).
2. Đặt thành công: trả 201, ghế bị trừ đúng, có paymentRef, totalAmount đúng với cả khách STANDARD và GOLD.
3. Trả 400 khi thiếu trường hoặc quantity ngoài khoảng 1 đến 5. Trả 404 khi khách hoặc suất không tồn tại. Trả 409 NOT_ENOUGH_SEATS và dữ liệu không đổi khi không đủ ghế.
4. Nhiều luồng cùng đặt một suất, lẫn cả request bị thanh toán từ chối. Phải đảm bảo:
   - không bán vượt ghế, available_seats không âm;
   - ghế ban đầu = ghế còn lại + tổng vé CONFIRMED bán thêm;
   - vé CONFIRMED nào cũng có paymentRef;
   - khi còn đủ ghế thì request hợp lệ phải đặt được.

Test không được phụ thuộc thứ tự chạy. Chạy ./gradlew test ít nhất 3 lần liên tiếp và báo cáo kết quả thật.
Test nào đỏ thì tìm nguyên nhân và sửa code, không sửa test cho qua.

Cuối cùng điền vào bai_lam.md, dựa trên kết quả thật đã chạy:
- cách chống bán vượt ghế;
- cách hoàn tác khi thanh toán lỗi;
- danh sách test (tên lớp, tên test, mỗi test kiểm tra điều gì).
```

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Prompt 1: giao AI cài đặt POST /api/bookings đủ 6 quy tắc nghiệp vụ, chống bán vượt ghế, hoàn tác khi thanh toán lỗi, ràng buộc CHECK và phần huỷ vé. | Tạo gói booking (CreateBookingRequest, BookingResponse, BookingService, BookingController); thêm `decreaseSeats`, `increaseSeats` (UPDATE có điều kiện) vào ShowtimeRepository và `cancelIfConfirmed` vào BookingRepository; thêm NotEnoughSeatsException, InvalidStateException và 3 handler 402 PAYMENT_FAILED, 409 NOT_ENOUGH_SEATS, 409 INVALID_STATE; thêm CHECK vào schema.sql. Theo đúng prompt, gọi thanh toán ngoài transaction, bị từ chối thì cộng trả ghế. | Giữ phần lớn. Kiểm chứng bằng cách chạy ứng dụng và gọi thử: khách 2 đặt 2 vé suất 9 ra 201 với totalAmount 160.000 (đúng ví dụ của đề); khách GOLD đặt 2 vé suất 120.000 ra 228.000; quantity 0 hoặc 6 ra 400; khách hoặc suất không tồn tại ra 404; suất hết ghế ra 409; 5 vé suất 250.000 ra 402 và ghế vẫn 40; huỷ vé ra 200 CANCELLED, huỷ lại ra 409 INVALID_STATE. Riêng cách gọi thanh toán ngoài transaction bị sửa sau đó (xem dòng 3). |
| 2 | Prompt 2: giao AI viết test JUnit 5 cho các tình huống khó và chạy `./gradlew test` nhiều lần. | Viết lớp BookingApiTest gồm 8 test (danh sách ở mục trên). Mỗi test tự tạo dữ liệu riêng để không phụ thuộc data.sql và thứ tự chạy. | Giữ. Lần chạy đầu 7/8 test xanh; test đồng thời có lẫn thanh toán bị từ chối đỏ cả 3 lần (xem dòng 3 và 4). Sau khi sửa, `./gradlew test` chạy 5 lần liên tiếp, lần nào cũng 10/10 test xanh (8 test của BookingApiTest và 2 test của TuKiemTraTest). |
| 3 | (Trong lúc làm Prompt 2) Test đồng thời hỗn hợp đỏ: suất 6 ghế, 3 request 5 vé bị từ chối thanh toán và 6 request 1 vé hợp lệ; có lần chỉ 1 request hợp lệ đặt được, 5 request bị 409 dù suất vẫn còn đủ ghế. Yêu cầu AI tìm nguyên nhân. | AI giải thích: với cách gọi thanh toán ngoài transaction, request sắp bị từ chối vẫn tạm giữ 5 ghế trong khoảng 80 ms chờ cổng thanh toán, nên request khác thấy thiếu ghế và nhận 409 nhầm, vi phạm Mục 4.3.2. Gợi ý gộp trừ ghế, thanh toán và lưu vé vào một transaction; bị từ chối thì Spring tự rollback. | Sửa theo gợi ý: thêm `@Transactional` cho `create`, bỏ đoạn try/catch cộng trả ghế (code ngắn hơn). Lo ngại giữ khoá lâu có thể vượt LOCK_TIMEOUT nên kiểm chứng trên ứng dụng thật: 200 request đồng thời vào suất 100 ghế cho đúng 100 lần 201, 100 lần 409, còn 0 ghế, không có 500 (khoảng 10,6 giây); 60 request hỗn hợp vào suất 40 ghế (20 request 5 vé vượt hạn mức, 40 request 1 vé) cho 40/40 request hợp lệ nhận 201, request vượt hạn mức nhận 402 hoặc 409, còn 0 ghế, không có 500. |
| 4 | (Trong lúc làm Prompt 2) Sau khi sửa, test hỗn hợp vẫn đỏ vì 2 request 5 vé nhận 409 thay vì 402. Yêu cầu AI tìm nguyên nhân. | AI phân tích: kỳ vọng của test sai. Nếu các request 1 vé đến lượt trước, suất chỉ còn dưới 5 ghế; khi đó request 5 vé thật sự không đủ ghế nên 409 là đúng quy tắc 3 (kiểm tra ghế trước khi thanh toán). Gợi ý sửa test: request hợp lệ phải nhận 201; request vượt hạn mức nhận 402 hoặc 409, không bao giờ 201. | Giữ. Đây là sửa kỳ vọng cho đúng nghiệp vụ, không nới lỏng test: test mới vẫn bắt được lỗi của cách cũ ở dòng 3 (lúc đó chính request hợp lệ bị 409). |
| 5 | Tính totalAmount cho khách GOLD giảm 5% và làm tròn xuống thế nào? | Tính bằng số nguyên: `giá × số vé × 95 / 100` (phép chia nguyên của long tự làm tròn xuống), không dùng double vì sai số dấu phẩy động. AI chỉ ra dữ liệu mẫu trong data.sql đang giảm 10% (vé id 1: 2 × 120.000 = 216.000), khác với đề ghi 5%. | Giữ, làm theo đề (5%). Kiểm chứng: test `goldCustomer_gets5PercentDiscount_roundedDown` (giá 33.333 ra 31.666, đúng làm tròn xuống) và gọi thử trên ứng dụng (khách GOLD đặt 2 vé suất 120.000 ra 228.000). |
