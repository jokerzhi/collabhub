package com.collabhub.platform.api;

import com.collabhub.platform.error.BusinessException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 统一分页参数的边界测试。
 *
 * <p>覆盖默认值、非数字、非法页码和 size 上限，确保所有模块使用相同规则与错误码。
 *
 * @date 2026-12-21 14:43
 */
class PageQueryTest {

    @Test
    void appliesDefaultsWhenParametersAreMissingOrBlank() {
        assertThat(PageQuery.parse(null, null)).isEqualTo(new PageQuery(1, 20));
        assertThat(PageQuery.parse("", " ")).isEqualTo(new PageQuery(1, 20));
    }

    @Test
    void parsesValidPageAndSize() {
        assertThat(PageQuery.parse("2", "50")).isEqualTo(new PageQuery(2, 50));
    }

    @Test
    void rejectsNonNumericParameters() {
        assertThatThrownBy(() -> PageQuery.parse("abc", "20"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void rejectsPageBelowOne() {
        assertThatThrownBy(() -> new PageQuery(0, 20))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void rejectsSizeAboveOneHundred() {
        assertThatThrownBy(() -> new PageQuery(1, 101))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("VALIDATION_FAILED");
    }
}
