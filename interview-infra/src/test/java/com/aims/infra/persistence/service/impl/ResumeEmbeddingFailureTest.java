package com.aims.infra.persistence.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aims.ai.facade.AiChatFacade;
import com.aims.ai.router.ModelRouter;
import com.aims.core.common.ErrorCode;
import com.aims.core.common.exception.BizException;
import com.aims.infra.persistence.entity.ResumeEntity;
import com.aims.infra.persistence.mapper.ResumeMapper;
import com.aims.infra.persistence.service.CandidateService;
import com.aims.infra.persistence.service.ResumeExperienceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.minio.MinioClient;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ResumeEmbeddingFailureTest {
    @Test
    void providerFailureIsPersistedAndReturnedWithoutRawPayload() {
        ResumeMapper mapper = mock(ResumeMapper.class);
        ModelRouter router = mock(ModelRouter.class);
        ResumeEntity entity = new ResumeEntity();
        entity.setId(1L);
        entity.setRawText("synthetic resume");
        when(mapper.selectById(1L)).thenReturn(entity);
        when(mapper.claimEmbedding(1L)).thenReturn(1);
        when(router.embed(anyString()))
                .thenThrow(new RuntimeException("401 invalid_api_key secret-key private-resume"));
        var service =
                new ResumeServiceImpl(
                        mapper,
                        mock(MinioClient.class),
                        mock(AiChatFacade.class),
                        router,
                        new ObjectMapper(),
                        mock(ResumeExperienceService.class),
                        mock(CandidateService.class));
        BizException failure = assertThrows(BizException.class, () -> service.embed(1L));
        var message = ArgumentCaptor.forClass(String.class);
        verify(mapper).markEmbeddingFailed(eq(1L), message.capture());
        assertEquals(ErrorCode.EMBEDDING_FAILED, failure.getErrorCode());
        assertEquals(message.getValue(), failure.getMessage());
        assertTrue(message.getValue().contains("鉴权失败"));
        assertFalse(message.getValue().contains("secret-key"));
        assertFalse(message.getValue().contains("private-resume"));
        verify(mapper, never()).markEmbedded(anyLong(), anyString(), anyString(), anyInt());
    }
}
