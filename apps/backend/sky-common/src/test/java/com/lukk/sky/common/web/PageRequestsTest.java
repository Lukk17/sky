package com.lukk.sky.common.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("PageRequests")
class PageRequestsTest {

    @Test
    @DisplayName("of_whenNothingIsSent_thenUsesPageZeroSizeTwentyAndTheDefaultSort")
    void of_whenNothingIsSent_thenUsesDefaults() {
        // given
        Sort defaultSort = Sort.by("id");

        // when
        PageRequest request = PageRequests.of(null, null, null, defaultSort);

        // then
        assertThat(request).isEqualTo(PageRequest.of(0, 20, defaultSort));
    }

    @Test
    @DisplayName("of_whenPageSizeAndSortAreSent_thenUsesThem")
    void of_whenPageSizeAndSortAreSent_thenUsesThem() {
        // when
        PageRequest request = PageRequests.of(2, 5, List.of("hotelName,desc"), Sort.by("id"));

        // then
        assertThat(request).isEqualTo(PageRequest.of(2, 5, Sort.by(Sort.Order.desc("hotelName"))));
    }

    @Test
    @DisplayName("parseSort_whenSeveralEntriesAreSent_thenKeepsTheirOrder")
    void parseSort_whenSeveralEntriesAreSent_thenKeepsTheirOrder() {
        // when
        Sort sort = PageRequests.parseSort(List.of("hotelName,asc", "createdAt,desc"));

        // then
        assertThat(sort).isEqualTo(Sort.by(
                Sort.Order.asc("hotelName"),
                Sort.Order.desc("createdAt")));
    }

    @Test
    @DisplayName("parseSort_whenTheDirectionIsAbsentOrUnknown_thenFallsBackToAscending")
    void parseSort_whenTheDirectionIsAbsentOrUnknown_thenFallsBackToAscending() {
        assertThat(PageRequests.parseSort(List.of("hotelName")))
                .isEqualTo(Sort.by(Sort.Order.asc("hotelName")));
        assertThat(PageRequests.parseSort(List.of("createdAt", "sideways")))
                .isEqualTo(Sort.by(Sort.Order.asc("createdAt")));
    }

    @Test
    @DisplayName("parseSort_whenNothingUsableIsSent_thenReturnsUnsorted")
    void parseSort_whenNothingUsableIsSent_thenReturnsUnsorted() {
        assertThat(PageRequests.parseSort(null)).isEqualTo(Sort.unsorted());
        assertThat(PageRequests.parseSort(List.of())).isEqualTo(Sort.unsorted());
        assertThat(PageRequests.parseSort(List.of("   ", ",", " ,"))).isEqualTo(Sort.unsorted());
    }

    @Test
    @DisplayName("of_whenThePageOrSizeIsOutOfRange_thenFallsBackToTheDefaults")
    void of_whenThePageOrSizeIsOutOfRange_thenFallsBackToTheDefaults() {
        // when
        PageRequest request = PageRequests.of(-1, 0, List.of("id,asc"), Sort.unsorted());

        // then
        assertThat(request).isEqualTo(PageRequest.of(0, 20, Sort.by("id")));
    }
}
