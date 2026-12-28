package com.css.billing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.billing.entity.Bill;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;

/**
 * bill 表 Mapper。
 */
@Mapper
public interface BillMapper extends BaseMapper<Bill> {

    /**
     * 按业务唯一键 (student_id, month) 锁定最新账单行：用于唯一键冲突后重查，避免重复插入。
     */
    @Select("SELECT *, create_time AS created_at, update_time AS updated_at FROM css_bill "
            + "WHERE student_id = #{studentId} AND month = #{month} LIMIT 1 FOR UPDATE")
    Bill selectByStudentMonthForUpdate(@Param("studentId") Long studentId, @Param("month") String month);

    /**
     * 当前教师指定收款日期区间内已收账单金额合计（分）；无匹配行返回 0。
     * 口径固定为 status=PAID，按 paid_date 归属（不按收费单 month）。
     */
    @Select("""
            SELECT COALESCE(SUM(total_amount), 0)
            FROM css_bill
            WHERE teacher_id = #{teacherId}
              AND status = #{status}
              AND paid_date >= #{start}
              AND paid_date <= #{end}
            """)
    long sumPaidAmount(@Param("teacherId") Long teacherId, @Param("status") String status,
                       @Param("start") LocalDate start, @Param("end") LocalDate end);
}
