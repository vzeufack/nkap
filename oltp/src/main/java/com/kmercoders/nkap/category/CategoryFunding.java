package com.kmercoders.nkap.category;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * How much of an expense category's planned allocation has been funded within a budget.
 * "Funded" is the net of money moved into the category this month (transfers and balance
 * adjustments) - spending is deliberately excluded, so a category stays "funded" as it's spent down.
 */
public class CategoryFunding {

    public enum Status { NOT_PLANNED, UNFUNDED, PARTIAL, FUNDED, OVERFUNDED }

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final BigDecimal allocation;
    private final BigDecimal funded;
    private final Status status;
    private final int percent;

    private CategoryFunding(BigDecimal allocation, BigDecimal funded, Status status, int percent) {
        this.allocation = allocation;
        this.funded     = funded;
        this.status     = status;
        this.percent    = percent;
    }

    public static CategoryFunding of(BigDecimal allocation, BigDecimal funded) {
        boolean hasAllocation = allocation.signum() > 0;

        Status status;
        if (!hasAllocation) {
            status = funded.signum() > 0 ? Status.OVERFUNDED : Status.NOT_PLANNED;
        } else if (funded.signum() <= 0) {
            status = Status.UNFUNDED;
        } else {
            int comparison = funded.compareTo(allocation);
            status = comparison < 0 ? Status.PARTIAL : comparison == 0 ? Status.FUNDED : Status.OVERFUNDED;
        }

        int percent;
        if (status == Status.OVERFUNDED || status == Status.FUNDED) {
            percent = 100;
        } else if (status == Status.PARTIAL) {
            // floor, and never round a partially funded category down to an empty bar
            percent = Math.max(1, funded.multiply(HUNDRED).divide(allocation, 0, RoundingMode.FLOOR).intValue());
        } else {
            percent = 0;
        }

        return new CategoryFunding(allocation, funded, status, percent);
    }

    public BigDecimal getAllocation() { return allocation; }
    public BigDecimal getFunded()     { return funded; }
    public Status getStatus()         { return status; }
    public int getPercent()           { return percent; }

    public boolean isVisible() {
        return status != Status.NOT_PLANNED;
    }

    public String getCssModifier() {
        return status.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    public String getTooltip() {
        return switch (status) {
            case NOT_PLANNED -> "Nothing allocated";
            case UNFUNDED    -> "Not funded (" + format(funded.max(BigDecimal.ZERO)) + " of " + format(allocation) + ")";
            case PARTIAL     -> format(funded) + " of " + format(allocation) + " funded";
            case FUNDED      -> "Fully funded (" + format(allocation) + ")";
            case OVERFUNDED  -> format(funded) + " of " + format(allocation) + " funded — "
                                    + format(funded.subtract(allocation)) + " over";
        };
    }

    private static String format(BigDecimal amount) {
        return String.format(Locale.US, "$%,.2f", amount);
    }
}
