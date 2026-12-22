package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.StudentCoach;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.StudentCoachMapper;
import com.gym.lesson.mapper.StudentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 学员与教练的归属关系（v1.4.0，PRD 3.2 / 4.4）：一名学员可同时指派给多名教练。
 *
 * 归属以 student_coach 关系表为准；student.coach_id 保留为「主教练」并由这里同步维护
 * （集合里最早指派的一位，没有教练时为空）。保留这一列有两个原因：回滚旧版 jar 时旧版仍靠它显示
 * 所属教练、隔离教练的数据范围；消课记录等处的「所属教练」展示也沿用它。
 *
 * 读归属一律走 effectiveCoachIds：关系表里没有记录但 student.coach_id 有值的，按 coach_id 认
 * （V7 回填之前的库、以及绕过服务层直插的测试数据都是这种形态），不会因为少一步回填就漏掉学员；
 * SQL 侧对应 {@link #restrictToCoach} 里的「或主教练就是该教练」。
 */
@Service
@RequiredArgsConstructor
public class StudentCoachService {

    /** IN 列表分批上限：导出全馆学员时一次查几千个 ID，分批避免超出数据库参数上限 */
    private static final int IN_BATCH = 500;

    /**
     * 教练数据范围的 EXISTS 条件。{0} 是 MyBatis-Plus 的参数占位（预编译参数），
     * 不把取值拼进 SQL；外层表不带别名，子查询里用 student.id 引用。
     */
    private static final String COACH_OF_STUDENT_SQL =
            "EXISTS (SELECT 1 FROM student_coach sc WHERE sc.student_id = student.id AND sc.coach_id = {0})";

    private final StudentCoachMapper studentCoachMapper;
    private final StudentMapper studentMapper;
    private final CoachMapper coachMapper;

    /** 把学员查询限定为「归属该教练的在册学员」 */
    public List<Student> studentsOfCoach(Long coachId) {
        LambdaQueryWrapper<Student> w = new LambdaQueryWrapper<Student>()
                .eq(Student::getIsArchived, 0);
        restrictToCoach(w, coachId);
        w.orderByAsc(Student::getExpireDate).orderByAsc(Student::getName);
        return studentMapper.selectList(w);
    }

    /** 给学员查询追加「归属该教练」条件（分页查询用） */
    public void restrictToCoach(LambdaQueryWrapper<Student> w, Long coachId) {
        w.and(x -> x.eq(Student::getCoachId, coachId).or().apply(COACH_OF_STUDENT_SQL, coachId));
    }

    /**
     * 归属该教练的全部学员 ID（含已归档）。统计教练的历史消课、续费时用：
     * 已归档学员的记录还在，按在册名单过滤会把它们算丢。
     */
    public List<Long> studentIdsOfCoach(Long coachId) {
        LambdaQueryWrapper<Student> w = new LambdaQueryWrapper<Student>()
                .select(Student::getId);
        restrictToCoach(w, coachId);
        return studentMapper.selectList(w).stream().map(Student::getId).toList();
    }

    /** 该教练是否带这名学员（数据范围校验、排课选人校验用） */
    public boolean isCoachOf(Long coachId, Student s) {
        if (coachId == null || s == null) {
            return false;
        }
        if (Objects.equals(coachId, s.getCoachId())) {
            return true;
        }
        return studentCoachMapper.selectCount(new LambdaQueryWrapper<StudentCoach>()
                .eq(StudentCoach::getStudentId, s.getId())
                .eq(StudentCoach::getCoachId, coachId)) > 0;
    }

    /**
     * 一批学员的归属教练 ID（学员 ID → 教练 ID 列表，按指派先后）；没有教练的学员对应空列表。
     * 名单、导出、指派弹窗的「所属教练」展示与「是否还有其他教练」判断都以它为准。
     */
    public Map<Long, List<Long>> effectiveCoachIds(Collection<Student> students) {
        Map<Long, List<Long>> result = new HashMap<>();
        if (students == null || students.isEmpty()) {
            return result;
        }
        List<Long> ids = students.stream().map(Student::getId).filter(Objects::nonNull).toList();
        Map<Long, List<Long>> byRelation = new HashMap<>();
        for (List<Long> chunk : partition(ids)) {
            for (StudentCoach sc : studentCoachMapper.selectList(new LambdaQueryWrapper<StudentCoach>()
                    .in(StudentCoach::getStudentId, chunk)
                    .orderByAsc(StudentCoach::getCreatedAt)
                    .orderByAsc(StudentCoach::getId))) {
                byRelation.computeIfAbsent(sc.getStudentId(), k -> new ArrayList<>()).add(sc.getCoachId());
            }
        }
        for (Student s : students) {
            List<Long> list = byRelation.get(s.getId());
            if (list == null) {
                result.put(s.getId(), s.getCoachId() == null ? List.of() : List.of(s.getCoachId()));
                continue;
            }
            // 正常数据里主教练一定在关系表里；万一不在（回填不完整的存量数据），并进来，读到的归属才是完整。
            // 主教练是最早指派的那位，排在最前，与正常数据的顺序一致
            if (s.getCoachId() != null && !list.contains(s.getCoachId())) {
                list.add(0, s.getCoachId());
            }
            result.put(s.getId(), List.copyOf(list));
        }
        return result;
    }

    /**
     * 一批学员的所属教练姓名（顿号拼接，按指派先后）；没有教练的学员不在结果里。
     * 已删除教练的姓名照常取到——历史记录里的经办人要显示名字。
     */
    public Map<Long, String> coachNames(Collection<Student> students) {
        Map<Long, List<Long>> byStudent = effectiveCoachIds(students);
        Set<Long> coachIds = byStudent.values().stream().flatMap(List::stream)
                .collect(Collectors.toCollection(HashSet::new));
        if (coachIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new HashMap<>();
        for (List<Long> chunk : partition(List.copyOf(coachIds))) {
            for (Coach c : coachMapper.selectBatchIds(chunk)) {
                names.put(c.getId(), c.getName());
            }
        }
        Map<Long, String> result = new HashMap<>();
        byStudent.forEach((studentId, cids) -> {
            String joined = cids.stream().map(names::get).filter(Objects::nonNull)
                    .collect(Collectors.joining("、"));
            if (!joined.isEmpty()) {
                result.put(studentId, joined);
            }
        });
        return result;
    }

    /** 每名教练名下的在册学员数（教练 ID → 人数；一名学员归属多名教练时各计一次） */
    public Map<Long, Integer> studentCountByCoach() {
        List<Student> actives = studentMapper.selectList(new LambdaQueryWrapper<Student>()
                .select(Student::getId, Student::getCoachId)
                .eq(Student::getIsArchived, 0));
        Map<Long, Integer> counts = new HashMap<>();
        effectiveCoachIds(actives).values().stream().flatMap(List::stream)
                .forEach(id -> counts.merge(id, 1, Integer::sum));
        return counts;
    }

    /** 某学员的归属记录（按指派先后） */
    public List<StudentCoach> listOfStudent(Long studentId) {
        return studentCoachMapper.selectList(new LambdaQueryWrapper<StudentCoach>()
                .eq(StudentCoach::getStudentId, studentId)
                .orderByAsc(StudentCoach::getCreatedAt)
                .orderByAsc(StudentCoach::getId));
    }

    /**
     * 覆盖式保存某学员的教练集合（新增/编辑学员表单用），并同步主教练。
     * 仍在集合里的教练保留原指派时间，所以主教练不会因为增删别的教练而变化；
     * 新加入的按传入顺序写入，先写入的是主教练。
     */
    @Transactional(rollbackFor = Exception.class)
    public void replaceCoaches(Long studentId, List<Long> coachIds) {
        Map<Long, LocalDateTime> assignedAt = new HashMap<>();
        for (StudentCoach sc : listOfStudent(studentId)) {
            assignedAt.put(sc.getCoachId(), sc.getCreatedAt());
        }
        studentCoachMapper.delete(new LambdaQueryWrapper<StudentCoach>()
                .eq(StudentCoach::getStudentId, studentId));
        Long branchId = branchOf(studentId);
        LocalDateTime now = LocalDateTime.now();
        for (Long coachId : coachIds) {
            StudentCoach sc = new StudentCoach();
            sc.setStudentId(studentId);
            sc.setBranchId(branchId);
            sc.setCoachId(coachId);
            sc.setCreatedAt(assignedAt.getOrDefault(coachId, now));
            studentCoachMapper.insert(sc);
        }
        syncPrimaryCoach(studentId);
    }

    /**
     * 给一批学员增加一名教练（学员指派弹窗勾选）：已在名下的跳过。
     * 原先没有任何教练的学员（教练账号被删除后释放出来的「未设置所属教练」），主教练随之变为该教练。
     *
     * @return 本次新增归属的学员
     */
    @Transactional(rollbackFor = Exception.class)
    public List<Student> addCoach(Collection<Student> students, Long coachId) {
        List<Student> added = new ArrayList<>();
        for (Student s : students) {
            List<StudentCoach> rows = listOfStudent(s.getId());
            // 存量数据可能只有主教练列、关系表里没有记录：先把主教练补进关系表（指派时间取建档时间，
            // 仍排在最前），再加新教练。否则加完之后关系表里只有新教练，读归属会把原教练漏掉
            if (s.getCoachId() != null && rows.stream().noneMatch(r -> Objects.equals(r.getCoachId(), s.getCoachId()))) {
                StudentCoach backfill = new StudentCoach();
                backfill.setStudentId(s.getId());
                backfill.setBranchId(s.getBranchId());
                backfill.setCoachId(s.getCoachId());
                backfill.setCreatedAt(s.getCreatedAt() == null ? LocalDateTime.now() : s.getCreatedAt());
                studentCoachMapper.insert(backfill);
            }
            boolean exists = rows.stream().anyMatch(r -> Objects.equals(r.getCoachId(), coachId));
            if (exists) {
                continue;
            }
            StudentCoach sc = new StudentCoach();
            sc.setStudentId(s.getId());
            sc.setBranchId(s.getBranchId());
            sc.setCoachId(coachId);
            studentCoachMapper.insert(sc);
            added.add(s);
            if (s.getCoachId() == null) {
                studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                        .eq(Student::getId, s.getId()).set(Student::getCoachId, coachId));
            }
        }
        return added;
    }

    /**
     * 给一批学员移除一名教练（学员指派弹窗取消勾选）。调用方须先确认学员移除后至少还有一名教练。
     * 被移除的正好是主教练时重新指派主教练（剩余教练里最早指派的一位）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void removeCoach(Collection<Student> students, Long coachId) {
        for (Student s : students) {
            studentCoachMapper.delete(new LambdaQueryWrapper<StudentCoach>()
                    .eq(StudentCoach::getStudentId, s.getId())
                    .eq(StudentCoach::getCoachId, coachId));
            if (Objects.equals(s.getCoachId(), coachId)) {
                syncPrimaryCoach(s.getId());
            }
        }
    }

    /**
     * 教练档案被删除：解除其全部学员归属（学员全部释放，此后没有其他教练的学员即「未设置所属教练」）。
     *
     * @return 被释放的学员 ID
     */
    @Transactional(rollbackFor = Exception.class)
    public List<Long> releaseAllStudents(Long coachId) {
        Set<Long> released = new HashSet<>();
        for (StudentCoach sc : studentCoachMapper.selectList(new LambdaQueryWrapper<StudentCoach>()
                .eq(StudentCoach::getCoachId, coachId))) {
            released.add(sc.getStudentId());
        }
        studentCoachMapper.delete(new LambdaQueryWrapper<StudentCoach>()
                .eq(StudentCoach::getCoachId, coachId));
        // 只靠主教练列关联的学员（V7 回填之前的库）也要释放
        for (Student s : studentMapper.selectList(new LambdaQueryWrapper<Student>()
                .select(Student::getId)
                .eq(Student::getCoachId, coachId))) {
            released.add(s.getId());
        }
        List<Long> ordered = new ArrayList<>(released);
        for (Long studentId : ordered) {
            syncPrimaryCoach(studentId);
        }
        return ordered;
    }

    /** 关系行跟着学员的分馆走（v1.5.0）：超管跨馆操作时不能落到超管自己的分馆 */
    private Long branchOf(Long studentId) {
        Student s = studentMapper.selectById(studentId);
        return s == null || s.getBranchId() == null ? com.gym.lesson.security.BranchScope.of(null) : s.getBranchId();
    }

    /** 重新计算主教练：集合里最早指派的一位；集合为空则置空（页面上标蓝色「未设置所属教练」） */
    public void syncPrimaryCoach(Long studentId) {
        List<StudentCoach> rows = listOfStudent(studentId);
        // updateById 会跳过 null 字段，置空必须走 UpdateWrapper 的 set
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, studentId)
                .set(Student::getCoachId, rows.isEmpty() ? null : rows.get(0).getCoachId()));
    }

    private static List<List<Long>> partition(List<Long> ids) {
        List<List<Long>> chunks = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += IN_BATCH) {
            chunks.add(ids.subList(i, Math.min(i + IN_BATCH, ids.size())));
        }
        return Collections.unmodifiableList(chunks);
    }
}
