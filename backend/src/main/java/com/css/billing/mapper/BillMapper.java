package com.css.billing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.billing.entity.Bill;
import org.apache.ibatis.annotations.Mapper;

/**
 * bill 表 Mapper。
 */
@Mapper
public interface BillMapper extends BaseMapper<Bill> {
}
