package com.css.common.dict.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("css_dict_item")
public class DictItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String dictType;

    private String itemCode;

    private String label;

    private Integer sortOrder;

    private Boolean enabled;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
