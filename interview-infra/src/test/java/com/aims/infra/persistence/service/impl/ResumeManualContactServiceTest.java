package com.aims.infra.persistence.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aims.ai.facade.AiChatFacade;
import com.aims.ai.router.ModelRouter;
import com.aims.core.common.exception.BizException;
import com.aims.core.resume.ParsedResume;
import com.aims.infra.persistence.entity.ResumeEntity;
import com.aims.infra.persistence.mapper.ResumeMapper;
import com.aims.infra.persistence.service.CandidateService;
import com.aims.infra.persistence.service.ResumeExperienceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.minio.MinioClient;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ResumeManualContactServiceTest {
    private ResumeMapper mapper;
    private ResumeServiceImpl service;

    @BeforeEach
    void setup() {
        mapper = mock(ResumeMapper.class);
        var entity = new ResumeEntity();
        entity.setId(1L);
        entity.setParseStatus("PARSED");
        when(mapper.selectById(1L)).thenReturn(entity);
        service =
                spy(
                        new ResumeServiceImpl(
                                mapper,
                                mock(MinioClient.class),
                                mock(AiChatFacade.class),
                                mock(ModelRouter.class),
                                new ObjectMapper(),
                                mock(ResumeExperienceService.class),
                                mock(CandidateService.class)));
        doNothing().when(service).embed(anyLong());
    }

    private ParsedResume parsed(String name, String phone, String email) {
        return new ParsedResume(
                name, phone, email, null, null, null, List.of(), List.of(), List.of(), List.of());
    }

    @Test
    void rejectsOversizedName() {
        assertThrows(
                BizException.class,
                () -> service.updateParsedResume(1L, parsed("N".repeat(101), null, null)));
        verify(mapper, never()).updateParsedJson(anyLong(), anyString());
    }

    @Test
    void rejectsOversizedPhone() {
        assertThrows(
                BizException.class,
                () -> service.updateParsedResume(1L, parsed("Name", "1".repeat(21), null)));
        verify(mapper, never()).updateParsedJson(anyLong(), anyString());
    }

    @Test
    void rejectsOversizedEmail() {
        assertThrows(
                BizException.class,
                () -> service.updateParsedResume(1L, parsed("Name", null, "e".repeat(101))));
        verify(mapper, never()).updateParsedJson(anyLong(), anyString());
    }

    @Test
    void acceptsColumnLimitsAndInvalidatesOldEmbedding() {
        service.updateParsedResume(1L, parsed("N".repeat(100), "1".repeat(20), "e".repeat(100)));
        verify(mapper).updateParsedJson(eq(1L), anyString());
        verify(mapper).invalidateEmbedding(1L);
    }
}
