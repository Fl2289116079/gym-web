package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gym.lesson.common.PageParam;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.entity.Notification;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.NotificationMapper;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.BranchScope;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.NotificationVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 站内通知（v1.5.0）：教练端收「学员请假」「新约课」，学员端收「候补补进」「自动签到结果」。
 * 通知按接收人账号隔离（数据层再按分馆隔离）；写入失败只记日志，不影响请假 / 约课 / 签到的主流程。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    /** 每个账号最多保留的通知条数，超出的旧通知在写入时顺手清理 */
    private static final int MAX_PER_USER = 200;

    private final NotificationMapper notificationMapper;
    private final SysUserMapper userMapper;

    /** 发给某位教练（其教练账号）；没有登录账号的教练档案不通知 */
    public void toCoach(Long coachId, String type, String title, String content, String link) {
        if (coachId == null) {
            return;
        }
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.COACH)
                .eq(SysUser::getCoachId, coachId)
                .eq(SysUser::getIsDeleted, 0)
                .last("LIMIT 1"));
        if (users.isEmpty()) {
            return;
        }
        push(users.get(0), type, title, content, link);
    }

    /**
     * 发给某分馆的全部在职分馆长（v1.10.0：学员请假除任课教练外，馆长端也要收到提示）。
     * 同一分馆可能有多个馆长账号，逐个写入；没有馆长账号时静默跳过。
     */
    public void toBranchAdmins(Long branchId, String type, String title, String content, String link) {
        if (branchId == null) {
            return;
        }
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.BRANCH_ADMIN)
                .eq(SysUser::getBranchId, branchId)
                .eq(SysUser::getIsDeleted, 0));
        for (SysUser u : users) {
            push(u, type, title, content, link);
        }
    }

    /** 发给某位学员（其学员账号） */
    public void toStudent(Long studentId, String type, String title, String content, String link) {
        if (studentId == null) {
            return;
        }
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.STUDENT)
                .eq(SysUser::getStudentId, studentId)
                .eq(SysUser::getIsDeleted, 0)
                .last("LIMIT 1"));
        if (users.isEmpty()) {
            return;
        }
        push(users.get(0), type, title, content, link);
    }

    public void push(SysUser to, String type, String title, String content, String link) {
        try {
            Notification n = new Notification();
            n.setBranchId(to.getBranchId() == null ? BranchScope.of(null) : to.getBranchId());
            n.setUserId(to.getId());
            n.setType(type);
            n.setTitle(title);
            n.setContent(content);
            n.setLink(link);
            n.setIsRead(0);
            notificationMapper.insert(n);
            // 只留最近的一批，表不会随时间无限增长
            long kept = notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                    .eq(Notification::getUserId, to.getId()));
            if (kept > MAX_PER_USER) {
                notificationMapper.delete(new LambdaQueryWrapper<Notification>()
                        .eq(Notification::getUserId, to.getId())
                        .eq(Notification::getIsRead, 1)
                        .orderByAsc(Notification::getId)
                        .last("LIMIT " + (kept - MAX_PER_USER)));
            }
        } catch (Exception e) {
            log.warn("写入站内通知失败（账号 {}，类型 {}）：{}", to.getId(), type, e.getMessage());
        }
    }

    /** 我的通知，最新的在前 */
    public PageResult<NotificationVO> page(LoginUser op, PageParam q) {
        Page<Notification> page = notificationMapper.selectPage(Page.of(q.safePageNum(), q.safePageSize()),
                new LambdaQueryWrapper<Notification>()
                        .eq(Notification::getUserId, op.getId())
                        .orderByDesc(Notification::getId));
        return PageResult.of(page.getTotal(), page.getRecords().stream().map(NotificationVO::from).toList());
    }

    public long unreadCount(LoginUser op) {
        return notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, op.getId())
                .eq(Notification::getIsRead, 0));
    }

    public void markAllRead(LoginUser op) {
        notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getUserId, op.getId())
                .eq(Notification::getIsRead, 0)
                .set(Notification::getIsRead, 1));
    }
}
