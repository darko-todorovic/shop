package com.shop.catalog.reservation;

import com.shop.catalog.config.ResilienceConfig;
import com.shop.catalog.config.SecurityConfig;
import com.shop.catalog.product.Product;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.util.List;

import static com.shop.catalog.TestTokens.withRole;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// The retry around the reservation (@Retryable on StockReservationController). The service is a mock that throws
// what a real commit throws when another transaction changed the product first, so a conflict happens on demand.
// Only the web layer starts (no database): the controller, security, the error handlers, and the retry proxy
@WebMvcTest(StockReservationController.class)
@Import({SecurityConfig.class, ResilienceConfig.class})
class StockReservationRetryTest {

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    StockReservationService reservationService;

    // The first attempt collides, the second one (a new transaction in real life) goes through
    @Test
    void aConflictIsRetried() {
        when(reservationService.reserve(any()))
                .thenThrow(conflict())
                .thenReturn(new ReservationResponse(17L, List.of()));

        assertThat(reserve()).hasStatusOk();

        verify(reservationService, times(2)).reserve(any());
    }

    @Test
    void whenTheConflictsDoNotStopTheAnswerIs409() {
        when(reservationService.reserve(any())).thenThrow(conflict());

        assertThat(reserve())
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("The data was changed by someone else at the same moment, please try again");

        verify(reservationService, times(4)).reserve(any()); // the first attempt + 3 retries
    }

    // Retrying only helps when the problem may be gone a moment later. "Not enough stock" will not be
    @Test
    void outOfStockIsNotRetried() {
        when(reservationService.reserve(any())).thenThrow(new OutOfStockException(17,
                List.of(new OutOfStockException.Shortage(25L, 1, 0))));

        assertThat(reserve()).hasStatus(HttpStatus.CONFLICT);

        verify(reservationService, times(1)).reserve(any());
    }

    // What JpaTransactionManager throws when the commit's "update ... where id = 25 and version = ?" finds no row
    private static ObjectOptimisticLockingFailureException conflict() {
        return new ObjectOptimisticLockingFailureException(Product.class, 25L);
    }

    private MvcTestResult reserve() {
        return mvc.post().uri("/internal/stock-reservations").with(withRole("service"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": 17, \"items\": [{\"productId\": 25, \"quantity\": 1}]}")
                .exchange();
    }
}
