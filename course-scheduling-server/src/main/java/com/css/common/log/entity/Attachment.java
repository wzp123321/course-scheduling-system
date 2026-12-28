package com.css.common.log.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 附件 → attachment（操作记录图片；上传时 log_id 为 null，写操作记录时绑定）。
 */
@Data
@TableName("css_attachment")
public class Attachment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long teacherId;

    private Long logId;

    private String url;

    private String originalName;

    private String contentType;

    private Long sizeBytes;

    @TableField("create_time")
    private LocalDateTime createdAt;
}
