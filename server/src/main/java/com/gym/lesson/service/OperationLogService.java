package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.dto.LogQueryDTO;
import com.gym.lesson.entity.OperationLog;
import com.gym.lesson.mapper.OperationLogMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.vo.OperationLogVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

/**
 * 操作日志（PRD FR-14）：登录、消课、续费、调整、档案增删改等关键操作留痕。
 * 日志写入失败不影响主流程。
 */
@Service
@RequiredArgsConstructor
public class OperationLogService {

    private final OperationLogMapper logMapper;

    /** 记录操作（登录后调用） */
    public void record(LoginUser operator, String action, String target, String detail) {
        insert(operator.getId(), operator.getRealName(), action, target, detail);
    }

    /** 记录登录环节事件（此时可能尚未形成登录态），operator 为目标账号实体 */
    public void recordLoginUser(com.gym.lesson.entity.SysUser u, String action,
                                String target, String detail) {
        insert(u.getId(), u.getRealName(), action, target, detail);
    }

    private void insert(Long operatorId, String realName, String action,
                        String target, String detail) {
        try {
            OperationLog l = new OperationLog();
            l.setOperatorId(operatorId);
            l.setRealName(realName);
            l.setAction(action);
            l.setTarget(target == null ? "" : target);
            l.setDetail(detail == null ? "" : detail);
            l.setIp(currentIp());
            logMapper.insert(l);
        } catch (Exception ignored) {
            // 日志失败不影响主流程
        }
    }

    /** 分页查询（管理侧） */
    public PageResult<OperationLogVO> page(LogQueryDTO q) {
        LambdaQueryWrapper<OperationLog> w = new LambdaQueryWrapper<>();
        if (q.getAction() != null && !q.getAction().isBlank()) {
            w.like(OperationLog::getAction, q.getAction());
        }
        if (q.getStart() != null) {
            w.ge(OperationLog::getCreatedAt, q.getStart().atStartOfDay());
        }
        if (q.getEnd() != null) {
            w.lt(OperationLog::getCreatedAt, q.getEnd().plusDays(1).atStartOfDay());
        }
        w.orderByDesc(OperationLog::getCreatedAt);
        Page<OperationLog> page = logMapper.selectPage(Page.of(q.safePageNum(), q.safePageSize()), w);
        List<OperationLogVO> list = page.getRecords().stream().map(OperationLogVO::from).toList();
        return PageResult.of(page.getTotal(), list);
    }

    private String currentIp() {
        try {
            var attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null && attrs.getRequest() != null) {
                return attrs.getRequest().getRemoteAddr();
            }
        } catch (Exception ignored) {
        }
        return "";
    }
}
