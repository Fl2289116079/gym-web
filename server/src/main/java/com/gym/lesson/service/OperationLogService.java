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

import jakarta.servlet.http.HttpServletRequest;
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
        insert(operator.getId(), operator.getRealName(), action, target, detail,
                operator.getBranchId() == null ? com.gym.lesson.security.BranchScope.of(operator) : operator.getBranchId());
    }

    /** 记录登录环节事件（此时可能尚未形成登录态），operator 为目标账号实体 */
    public void recordLoginUser(com.gym.lesson.entity.SysUser u, String action,
                                String target, String detail) {
        // 登录请求不带分馆数据范围，分馆要从账号上取，否则别的分馆的登录日志会记到第一个分馆
        insert(u.getId(), u.getRealName(), action, target, detail, u.getBranchId());
    }

    /** 系统自动动作（没有登录人）：@param branchId 该动作所属分馆，可空 */
    public void recordSystem(Long branchId, String operatorName, String action, String target, String detail) {
        insert(null, operatorName, action, target, detail, branchId);
    }

    private void insert(Long operatorId, String realName, String action,
                        String target, String detail, Long branchId) {
        try {
            OperationLog l = new OperationLog();
            l.setOperatorId(operatorId);
            l.setRealName(realName);
            l.setAction(action);
            l.setTarget(target == null ? "" : target);
            l.setDetail(detail == null ? "" : detail);
            l.setIp(currentIp());
            l.setBranchId(branchId);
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

    /**
     * 客户端真实 IP。线上请求都先经 Nginx 反代到本机 8080，TCP 对端地址恒为 127.0.0.1，
     * 所以优先取 Nginx 写入的 X-Real-IP（由 Nginx 覆盖写入，客户端伪造不了）；
     * 没有该头时取 X-Forwarded-For 的最后一跳（最后一跳才是代理追加的，前面的值客户端可以随便填）；
     * 两个头都没有才退回 TCP 对端地址（本机直连调试）。
     */
    private String currentIp() {
        try {
            var attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                HttpServletRequest request = attrs.getRequest();
                String realIp = request.getHeader("X-Real-IP");
                if (realIp != null && !realIp.isBlank()) {
                    return realIp.trim();
                }
                String forwarded = request.getHeader("X-Forwarded-For");
                if (forwarded != null) {
                    String[] hops = forwarded.split(",");
                    for (int i = hops.length - 1; i >= 0; i--) {
                        String hop = hops[i].trim();
                        if (!hop.isEmpty() && !"unknown".equalsIgnoreCase(hop)) {
                            return hop;
                        }
                    }
                }
                return request.getRemoteAddr();
            }
        } catch (Exception ignored) {
        }
        return "";
    }
}
