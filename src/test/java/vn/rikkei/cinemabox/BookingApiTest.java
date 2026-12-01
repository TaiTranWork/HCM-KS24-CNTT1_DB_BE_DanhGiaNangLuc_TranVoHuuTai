package vn.rikkei.cinemabox;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingApiTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void paymentDeclined_returns402_andRollsBackData() {
        long showtimeId = createShowtime(250_000, 10);
        long customerId = createCustomer("STANDARD");

        ResponseEntity<Map> response = book(customerId, showtimeId, 5);

        assertThat(response.getStatusCode().value()).isEqualTo(402);
        assertThat(response.getBody().get("error")).isEqualTo("PAYMENT_FAILED");
        assertThat(availableSeats(showtimeId)).isEqualTo(10);
        assertThat(confirmedTickets(showtimeId)).isZero();
    }

    @Test
    void successfulBooking_returns201_andDecreasesSeats() {
        long showtimeId = createShowtime(80_000, 10);
        long customerId = createCustomer("STANDARD");

        ResponseEntity<Map> response = book(customerId, showtimeId, 2);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        Map body = response.getBody();
        assertThat(body.get("totalAmount")).isEqualTo(160_000);
        assertThat(body.get("status")).isEqualTo("CONFIRMED");
        assertThat((String) body.get("paymentRef")).startsWith("PAY-");
        assertThat(availableSeats(showtimeId)).isEqualTo(8);
        assertThat(confirmedTickets(showtimeId)).isEqualTo(2);
    }

    @Test
    void goldCustomer_gets5PercentDiscount_roundedDown() {
        long showtimeId = createShowtime(33_333, 10);
        long customerId = createCustomer("GOLD");

        ResponseEntity<Map> response = book(customerId, showtimeId, 1);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getBody().get("totalAmount")).isEqualTo(31_666);
    }

    @Test
    void invalidBody_returns400() {
        long showtimeId = createShowtime(80_000, 10);
        long customerId = createCustomer("STANDARD");

        assertThat(book(customerId, showtimeId, 0).getStatusCode().value()).isEqualTo(400);
        assertThat(book(customerId, showtimeId, 6).getStatusCode().value()).isEqualTo(400);
        ResponseEntity<Map> missing = rest.postForEntity("/api/bookings", Map.of(), Map.class);
        assertThat(missing.getStatusCode().value()).isEqualTo(400);
        assertThat(missing.getBody().get("error")).isEqualTo("VALIDATION_FAILED");
        assertThat(availableSeats(showtimeId)).isEqualTo(10);
    }

    @Test
    void unknownCustomerOrShowtime_returns404() {
        long showtimeId = createShowtime(80_000, 10);
        long customerId = createCustomer("STANDARD");

        assertThat(book(999_999, showtimeId, 1).getStatusCode().value()).isEqualTo(404);
        assertThat(book(customerId, 999_999, 1).getStatusCode().value()).isEqualTo(404);
        assertThat(availableSeats(showtimeId)).isEqualTo(10);
    }

    @Test
    void notEnoughSeats_returns409_andChangesNothing() {
        long showtimeId = createShowtime(80_000, 2);
        long customerId = createCustomer("STANDARD");

        ResponseEntity<Map> response = book(customerId, showtimeId, 3);

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().get("error")).isEqualTo("NOT_ENOUGH_SEATS");
        assertThat(availableSeats(showtimeId)).isEqualTo(2);
        assertThat(confirmedTickets(showtimeId)).isZero();
    }

    @Test
    void manyConcurrentBookings_neverOversell() throws Exception {
        long showtimeId = createShowtime(100_000, 10);
        long customerId = createCustomer("STANDARD");

        List<Integer> statuses = sendConcurrently(customerId, showtimeId, List.of(
                1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1));

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(10);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(20);
        assertThat(availableSeats(showtimeId)).isZero();
        assertThat(confirmedTickets(showtimeId)).isEqualTo(10);
        assertThat(confirmedWithoutPaymentRef(showtimeId)).isZero();
    }

    @Test
    void concurrentBookingsMixedWithDeclinedPayments_keepDataCorrect() throws Exception {
        long showtimeId = createShowtime(250_000, 6);
        long customerId = createCustomer("STANDARD");

        List<Integer> statuses = sendConcurrently(customerId, showtimeId, List.of(5, 5, 5, 1, 1, 1, 1, 1, 1));

        List<Integer> declinedRequests = statuses.subList(0, 3);
        List<Integer> validRequests = statuses.subList(3, 9);
        assertThat(validRequests).containsOnly(201);
        assertThat(declinedRequests).allMatch(s -> s == 402 || s == 409);
        assertThat(availableSeats(showtimeId)).isZero();
        assertThat(confirmedTickets(showtimeId)).isEqualTo(6);
        assertThat(confirmedWithoutPaymentRef(showtimeId)).isZero();
    }

    private List<Integer> sendConcurrently(long customerId, long showtimeId, List<Integer> quantities) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(quantities.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int quantity : quantities) {
            futures.add(pool.submit(() -> {
                start.await();
                return book(customerId, showtimeId, quantity).getStatusCode().value();
            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get());
        }
        pool.shutdown();
        return statuses;
    }

    private ResponseEntity<Map> book(long customerId, long showtimeId, int quantity) {
        Map<String, Object> body = Map.of("customerId", customerId, "showtimeId", showtimeId, "quantity", quantity);
        return rest.postForEntity("/api/bookings", body, Map.class);
    }

    private long createShowtime(long price, int seats) {
        String name = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO movies (title, genre, duration_min, age_rating, release_date) "
                + "VALUES (?, 'ACTION', 100, 'P', '2026-12-01')", name);
        Long movieId = jdbc.queryForObject("SELECT id FROM movies WHERE title = ?", Long.class, name);
        jdbc.update("INSERT INTO rooms (name, total_seats) VALUES (?, ?)", name, seats);
        Long roomId = jdbc.queryForObject("SELECT id FROM rooms WHERE name = ?", Long.class, name);
        jdbc.update("INSERT INTO showtimes (movie_id, room_id, start_time, price, available_seats) "
                + "VALUES (?, ?, '2026-12-20 20:00:00', ?, ?)", movieId, roomId, price, seats);
        return jdbc.queryForObject("SELECT id FROM showtimes WHERE room_id = ?", Long.class, roomId);
    }

    private long createCustomer(String memberLevel) {
        String email = UUID.randomUUID() + "@test.com";
        jdbc.update("INSERT INTO customers (full_name, email, member_level) VALUES ('Test', ?, ?)", email, memberLevel);
        return jdbc.queryForObject("SELECT id FROM customers WHERE email = ?", Long.class, email);
    }

    private int availableSeats(long showtimeId) {
        return jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id = ?", Integer.class, showtimeId);
    }

    private int confirmedTickets(long showtimeId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(quantity), 0) FROM bookings "
                + "WHERE showtime_id = ? AND status = 'CONFIRMED'", Integer.class, showtimeId);
    }

    private int confirmedWithoutPaymentRef(long showtimeId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM bookings "
                + "WHERE showtime_id = ? AND status = 'CONFIRMED' AND payment_ref IS NULL", Integer.class, showtimeId);
    }
}
