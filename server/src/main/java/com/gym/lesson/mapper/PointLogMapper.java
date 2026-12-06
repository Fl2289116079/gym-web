package com.gym.lesson.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.gym.lesson.entity.PointLog;
import com.gym.lesson.vo.PointLogVO;
import org.apache.ibatis.annotations.Param;

/** 积分流水表访问。分页查询走 XML（联表取操作人姓名）。 */
public interface PointLogMapper extends BaseMapper<PointLog> {

    /** 某学员的积分流水（倒序分页，XML：mapper/PointLogMapper.xml#pageQuery） */
    IPage<PointLogVO> pageQuery(IPage<PointLogVO> page, @Param("studentId") Long studentId);
}
