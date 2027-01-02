package com.css.common.file;

import com.css.common.config.UploadProperties;
import com.css.common.file.vo.UploadResultVO;
import com.css.common.log.AttachmentMapper;
import com.css.common.log.entity.Attachment;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 图片上传（backend-design §2.4、api-contract.md §12.1）：
 * 校验 → 落盘 {app.upload.dir}/{yyyy}/{MM}/{uuid}.{ext} → 插入 attachment（log_id=NULL）→ 返回 UploadResultVO。
 * 原始文件名仅用于展示，不参与存储路径（防路径穿越）。
 */
@Slf4j
@Service
public class FileService {

    private static final int ORIGINAL_NAME_MAX_LENGTH = 255;
    private static final int CONTENT_TYPE_MAX_LENGTH = 100;
    private static final String URL_PREFIX = "/uploads/";

    private final UploadProperties uploadProperties;
    private final AttachmentMapper attachmentMapper;
    private final UploadUrlSigner uploadUrlSigner;

    public FileService(UploadProperties uploadProperties, AttachmentMapper attachmentMapper,
                       UploadUrlSigner uploadUrlSigner) {
        this.uploadProperties = uploadProperties;
        this.attachmentMapper = attachmentMapper;
        this.uploadUrlSigner = uploadUrlSigner;
    }

    /**
     * 上传图片并落库附件记录（尚未绑定操作记录）。
     *
     * @param file      上传文件
     * @param teacherId 当前教师 ID（JWT）
     * @return 附件 ID、访问 URL、原始文件名、大小
     * @throws BizException 40001 空文件；40005 类型或大小不合规
     */
    @Transactional(rollbackFor = Exception.class)
    public UploadResultVO upload(MultipartFile file, Long teacherId) {
        if (teacherId == null) {
            throw new IllegalArgumentException("teacherId 不能为空");
        }
        // 1. 非空校验 → 40001（字段级 fieldErrors.file）
        if (file == null || file.isEmpty() || file.getSize() <= 0L) {
            throw BizException.param("file", "上传文件不能为空");
        }
        // 2. 大小校验（≤ app.upload.max-file-size，默认 5MB）→ 40005
        long maxFileSize = uploadProperties.getMaxFileSize();
        if (file.getSize() > maxFileSize) {
            throw BizException.of(ErrorCode.UPLOAD_INVALID, "文件大小不能超过 " + formatLimit(maxFileSize));
        }
        // 3. 扩展名（小写）与 Content-Type 校验 → 40005
        String originalFilename = file.getOriginalFilename();
        String ext = resolveExtension(originalFilename);
        Set<String> allowedExtensions = uploadProperties.allowedExtensionSet();
        if (ext == null || !allowedExtensions.contains(ext)) {
            throw BizException.of(ErrorCode.UPLOAD_INVALID, "仅支持上传 " + String.join("/", allowedExtensions) + " 格式的图片");
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().trim();
        if (!contentType.toLowerCase(Locale.ROOT).startsWith("image/")) {
            throw BizException.of(ErrorCode.UPLOAD_INVALID, "仅支持上传图片文件");
        }
        // 4. 文件头魔数校验（与扩展名一致）→ 40005
        byte[] header = readHeader(file);
        if (!matchesMagic(ext, header)) {
            throw BizException.of(ErrorCode.UPLOAD_INVALID, "文件内容与文件类型不符");
        }

        // 5. 落盘：{app.upload.dir}/{yyyy}/{MM}/{uuid}.{ext}（日期按东八区）
        LocalDate today = DateTimeUtil.today();
        String year = String.format("%04d", today.getYear());
        String month = String.format("%02d", today.getMonthValue());
        String storedName = UUID.randomUUID() + "." + ext;
        Path baseDir = Paths.get(uploadProperties.getDir()).toAbsolutePath().normalize();
        Path targetDir = baseDir.resolve(year).resolve(month);
        Path target = targetDir.resolve(storedName).normalize();
        if (!target.startsWith(targetDir)) {
            // 存储名由 UUID + 白名单扩展名拼成，正常不会触发；兜底防路径穿越
            throw BizException.of(ErrorCode.UPLOAD_INVALID, "非法的文件名");
        }
        try {
            Files.createDirectories(targetDir);
            file.transferTo(target);
        } catch (IOException ex) {
            log.error("保存上传文件失败: {}", target, ex);
            throw BizException.of(ErrorCode.INTERNAL_ERROR, "文件保存失败");
        }
        String url = URL_PREFIX + year + "/" + month + "/" + storedName;

        // 6. 插入 attachment（log_id 为 NULL，后续写操作记录时绑定）
        String originalName = sanitizeOriginalName(originalFilename);
        Attachment attachment = new Attachment();
        attachment.setTeacherId(teacherId);
        attachment.setLogId(null);
        attachment.setUrl(url);
        attachment.setOriginalName(originalName);
        attachment.setContentType(truncate(contentType, CONTENT_TYPE_MAX_LENGTH));
        attachment.setSizeBytes(file.getSize());
        attachment.setCreatedAt(DateTimeUtil.now().withNano(0));
        try {
            attachmentMapper.insert(attachment);
        } catch (RuntimeException | Error ex) {
            // insert 失败时事务会回滚；同步清理已落盘文件，避免留下无 attachment 记录的孤儿文件
            deleteQuietly(target);
            throw ex;
        }

        return new UploadResultVO(attachment.getId(), uploadUrlSigner.sign(url), originalName, file.getSize());
    }

    /** 读取文件头最多 12 字节用于魔数比对；读取失败按类型不符处理。 */
    private static byte[] readHeader(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(12);
        } catch (IOException ex) {
            log.error("读取上传文件头失败", ex);
            throw BizException.of(ErrorCode.UPLOAD_INVALID, "文件内容与文件类型不符");
        }
    }

    /** 按扩展名比对文件头魔数：jpg/jpeg=FF D8 FF；png=89 50 4E 47；gif=GIF87a/GIF89a；webp=RIFF????WEBP。 */
    private static boolean matchesMagic(String ext, byte[] header) {
        switch (ext) {
            case "jpg":
            case "jpeg":
                return matchesBytes(header, 0, 0xFF, 0xD8, 0xFF);
            case "png":
                return matchesBytes(header, 0, 0x89, 0x50, 0x4E, 0x47);
            case "gif":
                return matchesAscii(header, 0, "GIF87a") || matchesAscii(header, 0, "GIF89a");
            case "webp":
                return matchesAscii(header, 0, "RIFF") && matchesAscii(header, 8, "WEBP");
            default:
                return false;
        }
    }

    private static boolean matchesBytes(byte[] header, int offset, int... expected) {
        if (header == null || header.length < offset + expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if ((header[offset + i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesAscii(byte[] header, int offset, String ascii) {
        if (header == null || header.length < offset + ascii.length()) {
            return false;
        }
        for (int i = 0; i < ascii.length(); i++) {
            if (header[offset + i] != (byte) ascii.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    /** 尽力删除已落盘文件；删除失败只记录日志，不遮蔽原始异常。 */
    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            log.error("清理上传文件失败: {}", path, ex);
        }
    }

    /** 取原始文件名扩展名（小写、不含点）；无扩展名或含非法字符返回 null。 */
    private static String resolveExtension(String originalFilename) {
        if (originalFilename == null) {
            return null;
        }
        String name = basename(originalFilename);
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return null;
        }
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return ext.matches("[a-z0-9]+") ? ext : null;
    }

    /** 原始文件名仅用于展示：去掉路径分隔符与前缀目录，截断到 255 字符内。 */
    private static String sanitizeOriginalName(String originalFilename) {
        if (originalFilename == null) {
            return "";
        }
        String name = basename(originalFilename).replace("/", "").replace("\\", "").trim();
        return truncate(name, ORIGINAL_NAME_MAX_LENGTH);
    }

    /** 取文件名最后一段（同时兼容 / 与 \ 分隔符）。 */
    private static String basename(String filename) {
        int slash = Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\'));
        return slash >= 0 ? filename.substring(slash + 1) : filename;
    }

    private static String truncate(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        return text.length() > maxLength ? text.substring(0, maxLength) : text;
    }

    private static String formatLimit(long maxFileSize) {
        long mb = 1024L * 1024L;
        if (maxFileSize >= mb && maxFileSize % mb == 0) {
            return (maxFileSize / mb) + "MB";
        }
        return maxFileSize + " 字节";
    }
}
