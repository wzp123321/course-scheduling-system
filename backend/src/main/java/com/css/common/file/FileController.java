package com.css.common.file;

import com.css.common.file.vo.UploadResultVO;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 图片上传接口：POST /api/files/upload（api-contract.md §12.1）。
 * 写请求的 X-Source-Client 由 SourceClientFilter 统一校验（缺失/非法 → 40003），此处只做绑定与调用。
 */
@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileService fileService;

    public FileController(FileService fileService) {
        this.fileService = fileService;
    }

    @PostMapping("/upload")
    public ApiResponse<UploadResultVO> upload(@CurrentTeacher LoginTeacher teacher,
                                             @RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(fileService.upload(file, teacher.id()));
    }
}
