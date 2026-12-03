package com.aims.infra.persistence.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aims.ai.facade.AiChatFacade;
import com.aims.ai.router.ModelRouter;
import com.aims.core.resume.ParsedResume;
import com.aims.infra.persistence.entity.CandidateEntity;
import com.aims.infra.persistence.entity.ResumeEntity;
import com.aims.infra.persistence.mapper.ResumeMapper;
import com.aims.infra.persistence.service.CandidateService;
import com.aims.infra.persistence.service.ResumeExperienceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.minio.MinioClient;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ResumeContactAutofillTest {
    private ResumeMapper mapper;
    private AiChatFacade ai;
    private ParsedResume modelOutput;
    private CandidateService candidates;
    private ResumeServiceImpl service;
    private ResumeEntity entity;

    @BeforeEach
    void setup() {
        mapper = mock(ResumeMapper.class);
        // These persistence tests accept either structured-output entry point.
        ai =
                mock(
                        AiChatFacade.class,
                        invocation -> {
                            if (invocation.getMethod().getName().startsWith("callForEntity")
                                    && invocation.getArguments().length == 4
                                    && invocation.getArgument(3) == ParsedResume.class) {
                                return modelOutput;
                            }
                            return RETURNS_DEFAULTS.answer(invocation);
                        });
        candidates = mock(CandidateService.class);
        entity = new ResumeEntity();
        entity.setId(1L);
        entity.setCandidateName("");
        entity.setRawText("Synthetic resume");
        when(mapper.claimParse(1L)).thenReturn(1);
        when(mapper.selectById(1L)).thenReturn(entity);
        service =
                new ResumeServiceImpl(
                        mapper,
                        mock(MinioClient.class),
                        ai,
                        mock(ModelRouter.class),
                        new ObjectMapper(),
                        mock(ResumeExperienceService.class),
                        candidates);
        // Do not start background embedding work in these parsing tests.
        service = spy(service);
        doNothing().when(service).embed(1L);
    }

    private void parsed(String name, String phone, String email) {
        modelOutput =
                new ParsedResume(
                        name, phone, email, null, null, null, List.of(), List.of(), List.of(),
                        List.of());
    }

    @Test
    void fillsParsedContactAndBindsCandidateFromPersistedValues() {
        parsed(" Extracted name ", " 20000 ", " extracted@example.test ");
        doAnswer(
                        invocation -> {
                            entity.setCandidateName("Extracted name");
                            entity.setPhone("20000");
                            entity.setEmail("extracted@example.test");
                            return 1;
                        })
                .when(mapper)
                .fillMissingContact(1L, "Extracted name", "20000", "extracted@example.test");
        CandidateEntity candidate = new CandidateEntity();
        candidate.setId(2L);
        when(candidates.findOrCreate("Extracted name", "20000", "extracted@example.test"))
                .thenReturn(candidate);
        assertSame(entity, service.parse(1L));
        verify(mapper).fillMissingContact(1L, "Extracted name", "20000", "extracted@example.test");
        verify(mapper).bindCandidateIfMissing(1L, 2L);
        verify(mapper).markParsed(eq(1L), anyString());
        verify(mapper, never()).markParseFailed(anyLong(), anyString());
    }

    @Test
    void candidateBindingUsesCurrentManualContactRatherThanModelOutput() {
        parsed("Model name", "20000", "model@example.test");
        entity.setCandidateName("Manual name");
        entity.setPhone("10000");
        entity.setEmail("manual@example.test");
        CandidateEntity candidate = new CandidateEntity();
        candidate.setId(3L);
        when(candidates.findOrCreate("Manual name", "10000", "manual@example.test"))
                .thenReturn(candidate);
        service.parse(1L);
        verify(candidates).findOrCreate("Manual name", "10000", "manual@example.test");
        verify(mapper).bindCandidateIfMissing(1L, 3L);
    }

    @Test
    void existingCandidateBindingIsNotReplaced() {
        parsed("Model name", "20000", "model@example.test");
        entity.setCandidateName("Manual name");
        entity.setCandidateId(4L);
        service.parse(1L);
        verifyNoInteractions(candidates);
        verify(mapper, never()).bindCandidateIfMissing(anyLong(), anyLong());
        verify(mapper).markParsed(eq(1L), anyString());
    }

    @Test
    void missingAndOversizedContactsDoNotFailParsing() {
        parsed(null, "1".repeat(21), " ");
        service.parse(1L);
        verify(mapper).fillMissingContact(1L, null, null, null);
        verifyNoInteractions(candidates);
        verify(mapper).markParsed(eq(1L), anyString());
    }

    @Test
    void oversizedNameAndEmailAreIgnoredInsteadOfTruncated() {
        parsed("N".repeat(101), null, "e".repeat(101));
        service.parse(1L);
        verify(mapper).fillMissingContact(1L, null, null, null);
        verify(mapper).markParsed(eq(1L), anyString());
    }

    @Test
    void contactsAtColumnLimitsAreAccepted() {
        parsed("N".repeat(100), "1".repeat(20), "e".repeat(100));
        service.parse(1L);
        verify(mapper).fillMissingContact(1L, "N".repeat(100), "1".repeat(20), "e".repeat(100));
    }

    @Test
    void invalidParsedResumeDoesNotFillContacts() {
        modelOutput = null;
        assertThrows(com.aims.core.common.exception.BizException.class, () -> service.parse(1L));
        verify(mapper, never()).fillMissingContact(anyLong(), any(), any(), any());
        verify(mapper, never()).markParsed(anyLong(), anyString());
    }
}
