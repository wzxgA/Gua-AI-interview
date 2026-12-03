package com.aims.infra.persistence.service.impl;

import com.aims.core.session.SessionStatus;
import com.aims.infra.persistence.entity.ReportEntity;
import com.aims.infra.persistence.mapper.ReportMapper;
import com.aims.infra.persistence.service.InterviewSessionService;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Persists the report and session completion atomically, outside the model call. */
@Service
public class ReportPersistenceService {

    private final ReportMapper reportMapper;
    private final InterviewSessionService sessionService;

    public ReportPersistenceService(
            ReportMapper reportMapper, InterviewSessionService sessionService) {
        this.reportMapper = reportMapper;
        this.sessionService = sessionService;
    }

    /**
     * 原子完成报告落库与会话收尾。
     *
     * <p>事务内全部使用 {@code REQUIRED} 传播（各 Service 方法自带 {@code @Transactional}），会加入本事务， 任一步失败整体回滚。
     *
     * @param sessionId 面试会话 ID
     * @param report 已构建好的报告实体（sessionId 由调用方设置）
     * @param totalScore 综合加权得分
     */
    @Transactional
    public void persistCompleted(Long sessionId, ReportEntity report, BigDecimal totalScore) {
        // 1) 报告 upsert（依赖 uk_report_session 唯一约束做幂等）
        reportMapper.upsert(report);
        // 2) 会话总分
        sessionService.updateTotalScore(sessionId, totalScore);
        // 3) 状态收尾：REPORTING → COMPLETED，并写结束时间
        sessionService.updateStatus(sessionId, SessionStatus.COMPLETED);
        sessionService.markEnded(sessionId);
        // 4) 评估流程标记置 DONE（消费端幂等守卫据此跳过重复投递）
        sessionService.updateEvaluationStatus(sessionId, "DONE");
    }
}
