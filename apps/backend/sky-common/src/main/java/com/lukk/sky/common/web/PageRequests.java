package com.lukk.sky.common.web;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the {@code page}, {@code size} and {@code sort} query parameters of the contract into a
 * Spring Data {@link PageRequest}.
 *
 * <p>The contract sends {@code sort} as repeated {@code property,asc} or {@code property,desc}
 * strings, which Spring Data does not parse on its own. This helper keeps that parsing in one
 * place instead of repeating it in every paged controller.
 */
public final class PageRequests {

    public static final int DEFAULT_PAGE = 0;

    public static final int DEFAULT_SIZE = 20;

    public static final int MAX_SIZE = 100;

    private static final String DESCENDING = "desc";

    private PageRequests() {
    }

    /**
     * Builds a page request, falling back to {@link #DEFAULT_PAGE} and {@link #DEFAULT_SIZE} for a
     * missing or out-of-range index and size, clamping the size to {@link #MAX_SIZE}, and falling
     * back to {@code defaultSort} when no usable sort entry arrived.
     *
     * @param page        zero-based page index, or {@code null} when absent
     * @param size        page size, or {@code null} when absent
     * @param sort        the raw {@code sort} entries, or {@code null} when absent
     * @param defaultSort the sort to use when {@code sort} carries no usable entry; never {@code null}
     * @return the page request the service takes
     */
    public static PageRequest of(
            @Nullable Integer page,
            @Nullable Integer size,
            @Nullable List<String> sort,
            Sort defaultSort) {
        int resolvedPage = page == null || page < DEFAULT_PAGE ? DEFAULT_PAGE : page;
        int resolvedSize = size == null || size < 1 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        Sort resolvedSort = parseSort(sort);

        return PageRequest.of(
                resolvedPage,
                resolvedSize,
                resolvedSort.isUnsorted() ? defaultSort : resolvedSort);
    }

    /**
     * Parses repeated {@code property,asc} / {@code property,desc} entries into a {@link Sort}.
     * A missing direction means ascending, which matches the contract default of {@code id,asc}.
     *
     * @param sort the raw entries, or {@code null} when absent
     * @return the parsed sort, or {@link Sort#unsorted()} when no usable entry exists
     */
    public static Sort parseSort(@Nullable List<String> sort) {
        List<String> tokens = flatten(sort);

        if (tokens.isEmpty()) {
            return Sort.unsorted();
        }

        List<Sort.Order> orders = new ArrayList<>();

        // Spring splits every comma-separated query value before the controller runs, so a
        // single sort=property,desc arrives here as [property, desc]. Re-pair the tokens the
        // same way the contract defines them: property first, direction second.
        for (int index = 0; index < tokens.size(); index += 2) {
            String property = tokens.get(index);
            orders.add(new Sort.Order(directionAfter(tokens, index), property));
        }

        return Sort.by(orders);
    }

    private static List<String> flatten(@Nullable List<String> sort) {
        if (sort == null || sort.isEmpty()) {
            return List.of();
        }

        List<String> tokens = new ArrayList<>();

        for (String entry : sort) {
            if (entry == null || entry.isBlank()) {
                continue;
            }

            for (String token : entry.split(",", -1)) {
                String trimmed = token.trim();

                if (!trimmed.isEmpty()) {
                    tokens.add(trimmed);
                }
            }
        }

        return tokens;
    }

    private static Sort.Direction directionAfter(List<String> tokens, int index) {
        int directionIndex = index + 1;
        boolean descending = directionIndex < tokens.size()
                && DESCENDING.equalsIgnoreCase(tokens.get(directionIndex));

        return descending ? Sort.Direction.DESC : Sort.Direction.ASC;
    }
}
