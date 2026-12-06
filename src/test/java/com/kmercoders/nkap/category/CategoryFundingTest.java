package com.kmercoders.nkap.category;

import com.kmercoders.nkap.category.CategoryFunding.Status;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class CategoryFundingTest {

    private static CategoryFunding funding(String allocation, String funded) {
        return CategoryFunding.of(new BigDecimal(allocation), new BigDecimal(funded));
    }

    @Test
    void noAllocationAndNoFunding_isNotPlannedAndHidden() {
        CategoryFunding f = funding("0.00", "0");
        assertThat(f.getStatus()).isEqualTo(Status.NOT_PLANNED);
        assertThat(f.isVisible()).isFalse();
        assertThat(f.getPercent()).isZero();
    }

    @Test
    void noAllocationButFunded_isOverfunded() {
        CategoryFunding f = funding("0.00", "25.00");
        assertThat(f.getStatus()).isEqualTo(Status.OVERFUNDED);
        assertThat(f.getPercent()).isEqualTo(100);
    }

    @Test
    void zeroFunding_isUnfunded() {
        CategoryFunding f = funding("200.00", "0");
        assertThat(f.getStatus()).isEqualTo(Status.UNFUNDED);
        assertThat(f.getPercent()).isZero();
        assertThat(f.getTooltip()).isEqualTo("Not funded ($0.00 of $200.00)");
    }

    @Test
    void negativeFunding_isUnfunded() {
        CategoryFunding f = funding("200.00", "-50.00");
        assertThat(f.getStatus()).isEqualTo(Status.UNFUNDED);
        assertThat(f.getPercent()).isZero();
    }

    @Test
    void partialFunding_isPartialWithFlooredPercent() {
        CategoryFunding f = funding("200.00", "150.00");
        assertThat(f.getStatus()).isEqualTo(Status.PARTIAL);
        assertThat(f.getPercent()).isEqualTo(75);
        assertThat(f.getCssModifier()).isEqualTo("partial");
        assertThat(f.getTooltip()).isEqualTo("$150.00 of $200.00 funded");
    }

    @Test
    void tinyPartialFunding_stillShowsSomeProgress() {
        assertThat(funding("10000.00", "1.00").getPercent()).isEqualTo(1);
    }

    @Test
    void almostFullFunding_doesNotRoundUpToFull() {
        CategoryFunding f = funding("200.00", "199.99");
        assertThat(f.getStatus()).isEqualTo(Status.PARTIAL);
        assertThat(f.getPercent()).isEqualTo(99);
    }

    @Test
    void exactFunding_isFundedRegardlessOfScale() {
        CategoryFunding f = funding("200", "200.00");
        assertThat(f.getStatus()).isEqualTo(Status.FUNDED);
        assertThat(f.getPercent()).isEqualTo(100);
    }

    @Test
    void fundingAboveAllocation_isOverfundedAndCappedAt100() {
        CategoryFunding f = funding("1000.00", "1250.50");
        assertThat(f.getStatus()).isEqualTo(Status.OVERFUNDED);
        assertThat(f.getPercent()).isEqualTo(100);
        assertThat(f.getTooltip()).isEqualTo("$1,250.50 of $1,000.00 funded — $250.50 over");
    }
}
