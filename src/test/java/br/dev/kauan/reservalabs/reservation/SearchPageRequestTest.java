package br.dev.kauan.reservalabs.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.dev.kauan.reservalabs.common.Exceptions.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

class SearchPageRequestTest {

    @Test
    void sortsByTheMappedPropertyAndBreaksTiesById() {
        PageRequest request = ReservationService.pageRequest(2, 10, "laboratory,desc");

        assertThat(request.getPageNumber()).isEqualTo(2);
        assertThat(request.getPageSize()).isEqualTo(10);
        assertThat(request.getSort()).containsExactly(Sort.Order.desc("laboratory.code"), Sort.Order.desc("id"));
    }

    @Test
    void directionDefaultsToAscending() {
        assertThat(ReservationService.pageRequest(0, 20, "createdAt").getSort())
                .containsExactly(Sort.Order.asc("createdAt"), Sort.Order.asc("id"));
    }

    @ParameterizedTest(name = "page={0}, size={1}, sort={2}")
    @CsvSource({
            "-1, 20, startsAt",
            "0, 0, startsAt",
            "0, 101, startsAt",
            "0, 20, requesterEmail",
            "0, 20, 'startsAt,up'",
            "0, 20, 'startsAt,asc,id'",
    })
    void rejectsInvalidPagingOrSorting(int page, int size, String sort) {
        assertThatThrownBy(() -> ReservationService.pageRequest(page, size, sort))
                .isInstanceOf(BadRequestException.class);
    }
}
