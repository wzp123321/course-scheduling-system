package com.css.feedback.service;

import com.css.feedback.config.FeedbackProperties;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.feedback.model.FeedbackRecord;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * 使用反馈文件存储：每条反馈一个 JSON 文件，使用进程内互斥保证单实例读写一致。
 * 不新增数据库表，避免改变既有迁移表清单；可通过 app.feedback.dir 指向持久化目录。
 */
@Component
public class FeedbackStore {

    private static final Logger LOG = LoggerFactory.getLogger(FeedbackStore.class);
    private static final String PREFIX = "feedback-";
    private static final String SUFFIX = ".json";

    private final FeedbackProperties properties;
    private final ObjectMapper objectMapper;
    private long maxId = 0L;
    private boolean initialized = false;

    public FeedbackStore(FeedbackProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public synchronized FeedbackRecord create(FeedbackRecord record) {
        ensureDirectory();
        initId();
        record.setId(++maxId);
        write(record);
        return record;
    }

    public synchronized Optional<FeedbackRecord> find(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        Path path = directory().resolve(fileName(id));
        if (!Files.exists(path)) {
            return Optional.empty();
        }
        return readFile(path);
    }

    public synchronized List<FeedbackRecord> listAll() {
        ensureDirectory();
        List<FeedbackRecord> result = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory())) {
            files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(PREFIX)
                            && path.getFileName().toString().endsWith(SUFFIX))
                    .forEach(path -> readFile(path).ifPresent(result::add));
        } catch (IOException e) {
            throw new IllegalStateException("读取反馈数据失败", e);
        }
        result.sort(Comparator.comparing(FeedbackRecord::getUpdatedAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return result;
    }

    public synchronized FeedbackRecord update(Long id, UnaryOperator<FeedbackRecord> updater) {
        FeedbackRecord existing = find(id)
                .orElseThrow(() -> BizException.of(ErrorCode.NOT_FOUND, "反馈不存在"));
        FeedbackRecord updated = updater.apply(existing);
        write(updated);
        return updated;
    }

    private void initId() {
        if (initialized) {
            return;
        }
        long currentMax = 0L;
        for (FeedbackRecord record : listAll()) {
            if (record.getId() != null && record.getId() > currentMax) {
                currentMax = record.getId();
            }
        }
        maxId = Math.max(maxId, currentMax);
        initialized = true;
    }

    private Optional<FeedbackRecord> readFile(Path path) {
        try {
            String json = Files.readString(path, StandardCharsets.UTF_8);
            return Optional.of(objectMapper.readValue(json, FeedbackRecord.class));
        } catch (IOException | RuntimeException e) {
            LOG.warn("忽略无法读取的反馈文件 {}: {}", path.getFileName(), e.getMessage());
            return Optional.empty();
        }
    }

    private void write(FeedbackRecord record) {
        ensureDirectory();
        Path target = directory().resolve(fileName(record.getId()));
        Path temp = directory().resolve(fileName(record.getId()) + ".tmp");
        try {
            String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(record);
            Files.writeString(temp, json, StandardCharsets.UTF_8);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("保存反馈数据失败", e);
        }
    }

    private void ensureDirectory() {
        try {
            Files.createDirectories(directory());
        } catch (IOException e) {
            throw new IllegalStateException("创建反馈数据目录失败", e);
        }
    }

    private Path directory() {
        return Path.of(properties.getDir()).toAbsolutePath().normalize();
    }

    private static String fileName(Long id) {
        return PREFIX + id + SUFFIX;
    }
}
