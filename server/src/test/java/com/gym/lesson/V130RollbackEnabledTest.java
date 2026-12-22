package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.PointPresetDTO;
import com.gym.lesson.dto.RollbackDTO;
import com.gym.lesson.dto.SnapshotCreateDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.DataSnapshot;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.PointPresetService;
import com.gym.lesson.service.SystemVersionService;
import com.gym.lesson.vo.RollbackResultVO;
import com.gym.lesson.vo.SnapshotOverviewVO;
import com.gym.lesson.vo.SnapshotVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 超管数据回档专项测试（显式开启 gym.rollback-enabled=true）：
 * 验证密码校验、业务表完整恢复、保留超管账号与密码、回档前自动留存保护快照且总量不超 3、
 * 回档后非超管在线会话被强制下线、回档后继续新增学员无主键冲突。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestPropertySource(properties = "gym.rollback-enabled=true")
class V130RollbackEnabledTest extends ServiceTestBase {

    @Autowired
    private SystemVersionService versionService;
    @Autowired
    private PointPresetService presetService;
    @Autowired
    private TestRestTemplate rest;

    @SuppressWarnings("unchecked")
    private String login(String username, String password) {
        Map<String, Object> resp = rest.postForEntity(
                "/api/v1/auth/login", Map.of("username", username, "password", password), Map.class).getBody();
        assertEquals(0, resp.get("code"), "登录应成功：" + resp);
        return (String) ((Map<String, Object>) resp.get("data")).get("token");
    }

    @Test
    void rollbackRestoresDataPreservesSuperSavesUndoAndInvalidatesOtherSessions() {
        // 1) 种入超管与分馆长，双方均登录
        SysUser superUser = new SysUser();
        superUser.setUsername("admin1");
        superUser.setPassword(BCrypt.hashpw("super-secret-1", BCrypt.gensalt()));
        superUser.setRealName("超级管理员");
        superUser.setRole(RoleConst.SUPER_ADMIN);
        superUser.setBranchId(1L);
        superUser.setStatus(1);
        superUser.setLoginFailCnt(0);
        userMapper.insert(superUser);

        SysUser branchUser = new SysUser();
        branchUser.setUsername("13900009999");
        branchUser.setPassword(BCrypt.hashpw("branch-pass-1", BCrypt.gensalt()));
        branchUser.setRealName("分馆长甲");
        branchUser.setRole(RoleConst.BRANCH_ADMIN);
        branchUser.setBranchId(1L);
        branchUser.setStatus(1);
        branchUser.setLoginFailCnt(0);
        userMapper.insert(branchUser);

        String superToken = login("admin1", "super-secret-1");
        String branchToken = login("13900009999", "branch-pass-1");

        LoginUser superOp = superAdmin();
        superOp.setId(superUser.getId());
        superOp.setUsername("admin1");

        // 2) 建立初始业务数据并保存快照 #1
        Coach c = insertCoach("回档测试教练");
        Student s1 = insertStudent("老学员", 15, c.getId());
        insertRecord(s1.getId(), 16, 15);
        PointPresetDTO p1 = new PointPresetDTO();
        p1.setName("旧快捷项");
        p1.setDelta(30);
        presetService.create(superOp, p1);

        SnapshotCreateDTO c1 = new SnapshotCreateDTO();
        c1.setTitle("节点1");
        SnapshotVO snap1 = versionService.createManualSnapshot(superOp, c1);

        // 3) 修改数据并再存两个快照，让总数达到上限 3
        insertStudent("新增学员B", 8, c.getId());
        SnapshotCreateDTO c2 = new SnapshotCreateDTO();
        c2.setTitle("节点2");
        versionService.createManualSnapshot(superOp, c2);

        insertStudent("新增学员C", 4, c.getId());
        SnapshotCreateDTO c3 = new SnapshotCreateDTO();
        c3.setTitle("节点3");
        versionService.createManualSnapshot(superOp, c3);
        assertEquals(3, studentMapper.selectCount(null));

        // 4) 超管在快照 #1 之后修改了自己密码：回档不能把超管密码还原掉
        SysUser pwdPatch = new SysUser();
        pwdPatch.setId(superUser.getId());
        pwdPatch.setPassword(BCrypt.hashpw("super-new-pwd", BCrypt.gensalt()));
        userMapper.updateById(pwdPatch);

        // 5) 密码错误应拒绝回档，数据不变
        RollbackDTO wrong = new RollbackDTO();
        wrong.setPassword("super-secret-1");
        assertThrows(BusinessException.class, () -> versionService.rollback(superOp, snap1.getId(), wrong));
        assertEquals(3, studentMapper.selectCount(null), "密码错误时数据不应变动");

        // 6) 输入新密码通过接口执行回档
        HttpHeaders superHeaders = new HttpHeaders();
        superHeaders.add("satoken", superToken);
        @SuppressWarnings("unchecked")
        Map<String, Object> rbResp = rest.exchange(
                "/api/v1/system/snapshots/" + snap1.getId() + "/rollback",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("password", "super-new-pwd"), superHeaders),
                Map.class).getBody();
        assertEquals(0, rbResp.get("code"), "回档应成功：" + rbResp);

        // 7) 验证数据恢复到节点 1
        assertEquals(1, studentMapper.selectCount(null));
        Student restored = studentMapper.selectById(s1.getId());
        assertNotNull(restored);
        assertEquals("老学员", restored.getName());
        assertLessons(15, restored.getLessonCount());
        assertEquals(1, consumptionMapper.selectCount(null));
        assertEquals(1, pointPresetMapper.selectCount(null));

        // 8) 验证保留上限仍为 3，且同时留有目标快照与回档前自动保护快照
        SnapshotOverviewVO afterOverview = versionService.snapshotOverview(superOp);
        assertTrue(afterOverview.isRollbackEnabled());
        assertEquals(3, afterOverview.getSnapshots().size());
        assertTrue(afterOverview.getSnapshots().stream()
                .anyMatch(s -> DataSnapshot.TRIGGER_PRE_ROLLBACK.equals(s.getTriggerType())),
                "回档前应自动留存保护快照");
        assertTrue(afterOverview.getSnapshots().stream()
                .anyMatch(s -> snap1.getId().equals(s.getId())),
                "目标快照本身不应在裁剪时被删掉");

        // 9) 验证超管密码与会话仍有效，而分馆长旧会话已失效（401）
        SysUser superAfter = userMapper.selectById(superUser.getId());
        assertTrue(BCrypt.checkpw("super-new-pwd", superAfter.getPassword()), "超管最新密码应保留");
        @SuppressWarnings("unchecked")
        Map<String, Object> superCheck = rest.exchange(
                "/api/v1/system/changelog", HttpMethod.GET, new HttpEntity<>(superHeaders), Map.class).getBody();
        assertEquals(0, superCheck.get("code"), "超管自身会话应继续有效");

        HttpHeaders branchHeaders = new HttpHeaders();
        branchHeaders.add("satoken", branchToken);
        @SuppressWarnings("unchecked")
        Map<String, Object> branchCheck = rest.exchange(
                "/api/v1/students?pageNum=1&pageSize=10", HttpMethod.GET, new HttpEntity<>(branchHeaders), Map.class).getBody();
        assertEquals(401, branchCheck.get("code"), "回档后其他角色在线会话应失效并重新登录");

        // 10) 回档后继续新增学员，自增主键不应冲突
        Student brandNew = insertStudent("回档后新生", 10, c.getId());
        assertNotNull(brandNew.getId());
        assertEquals(2, studentMapper.selectCount(null));

        // 11) 通过回档前保护快照可撤销回档（恢复回 3 名学员）
        Long undoId = afterOverview.getSnapshots().stream()
                .filter(s -> DataSnapshot.TRIGGER_PRE_ROLLBACK.equals(s.getTriggerType()))
                .findFirst().orElseThrow().getId();
        RollbackDTO undo = new RollbackDTO();
        undo.setPassword("super-new-pwd");
        RollbackResultVO undoResult = versionService.rollback(superOp, undoId, undo);
        assertEquals(3, undoResult.getStudentCount());
        assertEquals(3, studentMapper.selectCount(null));
    }
}
