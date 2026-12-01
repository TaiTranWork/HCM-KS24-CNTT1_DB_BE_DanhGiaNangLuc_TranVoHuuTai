package vn.rikkei.cinemabox.showtime;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface ShowtimeRepository extends JpaRepository<Showtime, Long> {

    List<Showtime> findByMovieIdOrderByStartTimeAsc(Long movieId);

    @Modifying
    @Transactional
    @Query("UPDATE Showtime s SET s.availableSeats = s.availableSeats - :quantity "
            + "WHERE s.id = :id AND s.availableSeats >= :quantity")
    int decreaseSeats(@Param("id") Long id, @Param("quantity") int quantity);

    @Modifying
    @Transactional
    @Query("UPDATE Showtime s SET s.availableSeats = s.availableSeats + :quantity WHERE s.id = :id")
    int increaseSeats(@Param("id") Long id, @Param("quantity") int quantity);
}
