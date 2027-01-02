package com.css.common.file;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.common.log.AttachmentMapper;
import com.css.common.log.entity.Attachment;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/files/upload 测试（tasks 4.1、api-contract.md §12.1）：
 * - 合法 png 成功：落盘 target/test-uploads/{yyyy}/{MM}/{uuid}.png、attachment(log_id=NULL)、url 可经 /uploads/** 访问；
 * - 非图片类型 / 超 5MB → 40005；空文件 / 缺 file 部件 → 40001；缺 X-Source-Client → 40003；无令牌 → 401；
 * - 扩展名统一小写、原始文件名去路径前缀仅作展示。
 */
class FileUploadTest extends AbstractApiTest {

    private static final String UPLOAD_URL = "/api/files/upload";
    private static final String TEST_UPLOAD_DIR = "./target/test-uploads";
    private static final byte[] PNG_BYTES = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 1, 2, 3, 4
    };

    @Autowired
    private TeacherMapper teacherMapper;

    @Autowired
    private AttachmentMapper attachmentMapper;

    @Test
    void uploadPngSucceedsPersistsAttachmentAndFileIsAccessible() throws Exception {
        Teacher teacher = createTeacher("13930000001");
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", PNG_BYTES);

        MvcResult result = mockMvc.perform(multipart(UPLOAD_URL).file(file)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher))
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.originalName").value("photo.png"))
                .andExpect(jsonPath("$.data.sizeBytes").value(PNG_BYTES.length))
                .andReturn();

        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("data");
        long id = data.get("id").asLong();
        String url = data.get("url").asText();
        // /uploads/{yyyy}/{MM}/{uuid}.png?exp=...&sig=...（签名 URL）
        assertTrue(url.matches("^/uploads/\\d{4}/\\d{2}/[0-9a-f\\-]{36}\\.png\\?exp=\\d+&sig=[0-9a-f]{64}$"),
                "unexpected url: " + url);
        String rawUrl = url.substring(0, url.indexOf('?'));

        // attachment 记录：归属当前教师、log_id=NULL、url/originalName/contentType/sizeBytes 正确
        Attachment saved = attachmentMapper.selectById(id);
        assertNotNull(saved);
        assertEquals(teacher.getId(), saved.getTeacherId());
        assertNull(saved.getLogId());
        assertEquals(rawUrl, saved.getUrl(), "库中只保存未签名相对路径");
        assertEquals("photo.png", saved.getOriginalName());
        assertEquals("image/png", saved.getContentType());
        assertEquals((long) PNG_BYTES.length, saved.getSizeBytes());
        assertNotNull(saved.getCreatedAt());

        // 落盘位置：{app.upload.dir}/{yyyy}/{MM}/{uuid}.png，内容一致
        Path baseDir = Paths.get(TEST_UPLOAD_DIR).toAbsolutePath().normalize();
        Path diskFile = baseDir.resolve(rawUrl.substring("/uploads/".length())).normalize();
        assertTrue(diskFile.startsWith(baseDir), "file must stay under upload dir: " + diskFile);
        assertTrue(Files.exists(diskFile), "uploaded file should exist on disk: " + diskFile);
        assertArrayEquals(PNG_BYTES, Files.readAllBytes(diskFile));

        // 未签名直接访问 /uploads/** 一律拒绝；有效签名 URL 可访问；篡改签名被拒绝
        mockMvc.perform(get(rawUrl))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PNG_BYTES));
        mockMvc.perform(get(rawUrl + "?exp=9999999999&sig=" + "0".repeat(64)))
                .andExpect(status().isForbidden());
    }

    @Test
    void uploadLowercasesExtensionAndSanitizesOriginalName() throws Exception {
        Teacher teacher = createTeacher("13930000002");
        byte[] jpegBytes = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};
        MockMultipartFile file = new MockMultipartFile("file", "..\\..\\fakepath\\IMG_0001.JPEG", "image/jpeg", jpegBytes);

        MvcResult result = mockMvc.perform(multipart(UPLOAD_URL).file(file)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher))
                        .header("X-Source-Client", "miniapp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.originalName").value("IMG_0001.JPEG"))
                .andExpect(jsonPath("$.data.sizeBytes").value(jpegBytes.length))
                .andReturn();

        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("data");
        String url = data.get("url").asText();
        assertTrue(url.matches("^/uploads/\\d{4}/\\d{2}/[0-9a-f\\-]{36}\\.jpeg\\?exp=\\d+&sig=[0-9a-f]{64}$"),
                "unexpected url: " + url);
        assertTrue(!url.contains("..") && !url.contains("fakepath"), "stored path must not trust original filename");

        Attachment saved = attachmentMapper.selectById(data.get("id").asLong());
        assertNotNull(saved);
        assertEquals("IMG_0001.JPEG", saved.getOriginalName());
        assertEquals("image/jpeg", saved.getContentType());
        assertNull(saved.getLogId());
    }

    @Test
    void uploadRejectsInvalidExtensionOrContentTypeWith40005() throws Exception {
        Teacher teacher = createTeacher("13930000003");
        String bearer = bearer(teacher);

        MockMultipartFile[] illegalFiles = new MockMultipartFile[]{
                // 扩展名不在白名单
                new MockMultipartFile("file", "note.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8)),
                new MockMultipartFile("file", "run.exe", "image/png", PNG_BYTES),
                new MockMultipartFile("file", "noext", "image/png", PNG_BYTES),
                // 扩展名合法但 Content-Type 非 image/*
                new MockMultipartFile("file", "fake.png", "text/plain", PNG_BYTES),
                new MockMultipartFile("file", "fake2.jpg", "application/octet-stream", PNG_BYTES),
                // 缺少 Content-Type
                new MockMultipartFile("file", "noctype.png", null, PNG_BYTES)
        };
        for (MockMultipartFile file : illegalFiles) {
            mockMvc.perform(multipart(UPLOAD_URL).file(file)
                            .header(HttpHeaders.AUTHORIZATION, bearer)
                            .header("X-Source-Client", "web-admin"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(40005));
        }
        // 校验失败不落库
        assertEquals(0L, countAttachments(teacher.getId()));
    }

    @Test
    void uploadRejectsOversizeFileWith40005() throws Exception {
        Teacher teacher = createTeacher("13930000004");
        byte[] oversize = new byte[5 * 1024 * 1024 + 1];
        MockMultipartFile file = new MockMultipartFile("file", "big.png", "image/png", oversize);

        mockMvc.perform(multipart(UPLOAD_URL).file(file)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher))
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40005));
        assertEquals(0L, countAttachments(teacher.getId()));
    }

    @Test
    void uploadRejectsEmptyFileWith40001() throws Exception {
        Teacher teacher = createTeacher("13930000005");
        MockMultipartFile empty = new MockMultipartFile("file", "empty.png", "image/png", new byte[0]);

        mockMvc.perform(multipart(UPLOAD_URL).file(empty)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher))
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.data.fieldErrors[0].field").value("file"))
                .andExpect(jsonPath("$.data.fieldErrors[0].message").value("上传文件不能为空"));
        assertEquals(0L, countAttachments(teacher.getId()));
    }

    @Test
    void uploadRejectsMissingFilePartWith40001() throws Exception {
        Teacher teacher = createTeacher("13930000006");

        mockMvc.perform(multipart(UPLOAD_URL)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher))
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.data.fieldErrors[0].field").value("file"));
        assertEquals(0L, countAttachments(teacher.getId()));
    }

    @Test
    void uploadWithoutSourceClientHeaderRejectedWith40003() throws Exception {
        Teacher teacher = createTeacher("13930000007");
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", PNG_BYTES);

        mockMvc.perform(multipart(UPLOAD_URL).file(file)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));
        assertEquals(0L, countAttachments(teacher.getId()));

        // system 不允许作为请求头
        mockMvc.perform(multipart(UPLOAD_URL).file(file)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher))
                        .header("X-Source-Client", "system"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));
        assertEquals(0L, countAttachments(teacher.getId()));
    }

    @Test
    void uploadWithoutTokenRejectedWith401() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", PNG_BYTES);

        mockMvc.perform(multipart(UPLOAD_URL).file(file)
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    // ------------------------------------------------------------------ helpers

    private long countAttachments(Long teacherId) {
        long count = attachmentMapper.selectCount(new LambdaQueryWrapper<Attachment>()
                .eq(Attachment::getTeacherId, teacherId));
        return count;
    }

    private String bearer(Teacher teacher) {
        return "Bearer " + jwtTokenProvider.generate(teacher.getId(), teacher.getPhone());
    }

    private Teacher createTeacher(String phone) {
        Teacher teacher = new Teacher();
        teacher.setPhone(phone);
        teacher.setPasswordHash("$2a$10$testpasswordhashtestpasswordhashtestpasswordhashtestpasswo");
        teacher.setName("上传教师");
        teacher.setCity("杭州");
        teacher.setProfileCompleted(true);
        teacherMapper.insert(teacher);
        assertNotNull(teacher.getId());
        return teacher;
    }
}
