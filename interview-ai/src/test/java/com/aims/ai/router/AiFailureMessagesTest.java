package com.aims.ai.router;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AiFailureMessagesTest {
    @Test
    void missingTierHasConfigurationHint() {
        String message =
                AiFailureMessages.describe(
                        new com.aims.core.common.exception.BizException(
                                com.aims.core.common.ErrorCode.MODEL_TIER_UNSUPPORTED),
                        "向量模型");
        assertTrue(message.contains("尚未配置"));
    }

    @ParameterizedTest
    @CsvSource({
        "401 invalid_api_key,鉴权失败",
        "403,访问被拒绝",
        "429 rate_limit,请求受限",
        "insufficient_quota,额度不足",
        "404 model_not_found,接口地址不存在",
        "SocketTimeoutException,超时",
        "ConnectException,连接失败"
    })
    void mapsProviderErrorsToSafeActionableMessages(String raw, String expected) {
        String message =
                AiFailureMessages.describe(
                        new RuntimeException(
                                "outer",
                                new RuntimeException(raw + " private-api-key private-resume")),
                        "向量模型");
        assertTrue(message.contains(expected));
        assertFalse(message.contains("private-api-key"));
        assertFalse(message.contains("private-resume"));
    }

    @Test
    void unknownFailureDoesNotExposeProviderResponse() {
        assertFalse(
                AiFailureMessages.describe(new RuntimeException("secret-payload"), "模型")
                        .contains("secret-payload"));
    }
}
