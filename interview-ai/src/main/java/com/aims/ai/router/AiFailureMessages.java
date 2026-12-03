package com.aims.ai.router;

import com.aims.core.common.ErrorCode;
import com.aims.core.common.exception.BizException;
import java.util.Locale;

/** 面向用户的固定错误提示；不回显供应商响应、密钥、提示词或简历内容。 */
public final class AiFailureMessages {
    private AiFailureMessages() {}

    public static String describe(Throwable error, String modelLabel) {
        StringBuilder causes = new StringBuilder();
        for (Throwable current = error;
                current != null && causes.length() < 16000;
                current = current.getCause()) {
            causes.append(current.getClass().getSimpleName())
                    .append(' ')
                    .append(current.getMessage())
                    .append(' ');
            if (current instanceof BizException biz
                    && biz.getErrorCode() == ErrorCode.MODEL_TIER_UNSUPPORTED) {
                return modelLabel + "尚未配置，请在系统设置 → AI 模型配置中配置对应档位。";
            }
            if (current.getCause() == current) break;
        }
        String detail = causes.toString().toLowerCase(Locale.ROOT);
        if (detail.contains("401")
                || detail.contains("invalid_api_key")
                || detail.contains("incorrect api key")) {
            return modelLabel + "鉴权失败，请在系统设置 → AI 模型配置中检查 API Key，以及密钥与服务地址的地域是否匹配。";
        }
        if (detail.contains("insufficient_quota")
                || detail.contains("insufficient balance")
                || detail.contains("arrearage")
                || detail.contains("402")) {
            return modelLabel + "额度不足或账户欠费，请检查模型服务账户余额和调用额度。";
        }
        if (detail.contains("403")) {
            return modelLabel + "访问被拒绝，请检查该模型是否已开通，以及 API Key 是否具有调用权限。";
        }
        if (detail.contains("429") || detail.contains("rate_limit")) {
            return modelLabel + "请求受限，请检查调用限额或稍后重试。";
        }
        if (detail.contains("timeout") || detail.contains("timed out")) {
            return modelLabel + "请求超时，本次生成已停止，请稍后重试或检查模型服务连接。";
        }
        if (detail.contains("404") || detail.contains("model_not_found")) {
            return modelLabel + "或接口地址不存在，请检查模型名称与 Base URL。";
        }
        if (detail.contains("connectexception")
                || detail.contains("unknownhost")
                || detail.contains("connection refused")) {
            return modelLabel + "连接失败，请检查模型服务地址和服务器网络。";
        }
        if (detail.contains("aioutputparseexception")) {
            return modelLabel + "返回的数据格式不符合要求，请重试或更换支持结构化输出的模型。";
        }
        return modelLabel + "调用失败，请检查系统设置 → AI 模型配置，或稍后重试。";
    }
}
