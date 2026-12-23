package com.css.billing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.billing.entity.Bill;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * bill 表 Mapper。
 */
@Mapper
public interface BillMapper extends BaseMapper<Bill> {

    /**
     * 按业务唯一键 (student_id, month) 锁定最新账单行：用于唯一键冲突后重查，避免重复插入。
     */
    @Select("SELECT * FROM bill WHERE student_id = #{studentId} AND month = #{month} LIMIT 1 FOR UPDATE")
    Bill selectByStudentMonthForUpdate(@Param("studentId") Long studentId, @Param("month") String month);
}
