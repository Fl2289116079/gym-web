package com.gym.lesson.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gym.lesson.entity.SysUser;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 系统账号表访问 */
public interface SysUserMapper extends BaseMapper<SysUser> {

    /**
     * 登录名是否被占用（全库口径，不按分馆过滤）：sys_user.username 是全库唯一索引，
     * 两个分馆各自有「张伟」时第二个也会加序号。占用判断如果只看本馆，会直接撞唯一索引报系统异常。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            <script>
            SELECT COUNT(*) FROM sys_user
            WHERE username = #{username} AND is_deleted = 0
            <if test="excludeId != null">AND id &lt;&gt; #{excludeId}</if>
            </script>
            """)
    long countUsername(@Param("username") String username, @Param("excludeId") Long excludeId);
}
