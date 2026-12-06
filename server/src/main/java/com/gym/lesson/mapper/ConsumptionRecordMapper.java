package com.gym.lesson.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.vo.ConsumptionVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 消课记录表访问。分页/列表查询走 XML（联表取学员/教练/操作人姓名）。
 */
public interface ConsumptionRecordMapper extends BaseMapper<ConsumptionRecord> {

    /** 分页查询（XML：mapper/ConsumptionMapper.xml#pageQuery） */
    IPage<ConsumptionVO> pageQuery(IPage<ConsumptionVO> page, @Param("q") RecordQueryDTO q);

    /** 不分页全量查询（导出用，XML：#listQuery） */
    List<ConsumptionVO> listQuery(@Param("q") RecordQueryDTO q);

    /** 今日已消课人次（count，区间半开 [start, end) 避免依赖数据库日期函数） */
    @Select("SELECT COUNT(*) FROM consumption_record "
            + "WHERE consume_time >= #{start} AND consume_time < #{end}")
    long countBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    /** 某学员今日已消课次数 */
    @Select("SELECT COUNT(*) FROM consumption_record "
            + "WHERE student_id = #{studentId} AND consume_time >= #{start} AND consume_time < #{end}")
    long countBetweenForStudent(@Param("studentId") Long studentId,
                                @Param("start") LocalDateTime start,
                                @Param("end") LocalDateTime end);
}
