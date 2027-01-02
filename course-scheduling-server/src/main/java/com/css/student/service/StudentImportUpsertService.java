package com.css.student.service;

import com.css.common.region.RegionResolver;
import com.css.common.web.BizException;
import com.css.common.web.PageResult;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.dto.StudentImportRequest;
import com.css.student.dto.StudentPriceUpdateRequest;
import com.css.student.dto.StudentQuery;
import com.css.student.dto.StudentSubjectAddRequest;
import com.css.student.dto.StudentUpdateRequest;
import com.css.student.vo.StudentDetailVO;
import com.css.student.vo.StudentImportErrorVO;
import com.css.student.vo.StudentImportUpsertResultVO;
import com.css.student.vo.StudentListItemVO;
import com.css.student.vo.StudentPriceVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 学生批量导入（更新 + 查重）：按“姓名 + 家长电话”匹配当前教师已有学生。
 * 无匹配时复用既有建档规则新增；唯一匹配时更新档案，并按表格已填学科更新单价或新增学科；
 * 文件内同键重复行被拒绝；多匹配（同名同电话多人）拒绝更新以避免改错人。每行独立事务。
 */
@Service
public class StudentImportUpsertService {

    private final StudentService studentService;
    private final StudentSubjectService studentSubjectService;
    private final RegionResolver regionResolver;
    private final TransactionTemplate rowTransactionTemplate;

    public StudentImportUpsertService(StudentService studentService,
                                      StudentSubjectService studentSubjectService,
                                      RegionResolver regionResolver,
                                      PlatformTransactionManager transactionManager) {
        this.studentService = studentService;
        this.studentSubjectService = studentSubjectService;
        this.regionResolver = regionResolver;
        this.rowTransactionTemplate = new TransactionTemplate(transactionManager);
    }

    public StudentImportUpsertResultVO importRows(Long teacherId, StudentImportRequest req) {
        List<StudentCreateRequest> rows = req == null || req.rows() == null ? List.of() : req.rows();
        List<StudentImportErrorVO> errors = new ArrayList<>();
        Map<String, Integer> firstRowByKey = new HashMap<>();
        int created = 0;
        int updated = 0;
        for (int i = 0; i < rows.size(); i++) {
            StudentCreateRequest row = rows.get(i);
            int excelRow = i + 2;
            String name = row == null ? "" : (row.name() == null ? "" : row.name());
            if (row == null) {
                errors.add(new StudentImportErrorVO(excelRow, "", "导入行不能为空"));
                continue;
            }
            String address = row.address() == null ? "" : row.address();
            if (regionResolver.resolve(address) == null) {
                errors.add(new StudentImportErrorVO(excelRow, name,
                        "家庭住址无法解析出省市区，请填写完整的省/市/区地址"));
                continue;
            }
            String key = keyOf(row);
            if (firstRowByKey.containsKey(key)) {
                errors.add(new StudentImportErrorVO(excelRow, name,
                        "文件内重复：与第 " + firstRowByKey.get(key) + " 行姓名和家长电话相同"));
                continue;
            }
            firstRowByKey.put(key, excelRow);
            try {
                List<StudentListItemVO> matches = findMatches(teacherId, row);
                if (matches.size() > 1) {
                    errors.add(new StudentImportErrorVO(excelRow, name,
                            "存在多名姓名和家长电话相同的学生，无法确定更新对象"));
                    continue;
                }
                boolean[] didUpdate = {false};
                rowTransactionTemplate.executeWithoutResult(status -> {
                    if (matches.isEmpty()) {
                        studentService.create(teacherId, row);
                    } else {
                        updateExisting(teacherId, matches.get(0), row);
                        didUpdate[0] = true;
                    }
                });
                if (didUpdate[0]) {
                    updated++;
                } else {
                    created++;
                }
            } catch (BizException ex) {
                errors.add(new StudentImportErrorVO(excelRow, name, ex.getMessage()));
            } catch (RuntimeException ex) {
                errors.add(new StudentImportErrorVO(excelRow, name, "导入失败：" + ex.getMessage()));
            }
        }
        return new StudentImportUpsertResultVO(rows.size(), created, updated, errors.size(), errors);
    }

    private void updateExisting(Long teacherId, StudentListItemVO existing, StudentCreateRequest row) {
        StudentUpdateRequest update = new StudentUpdateRequest(
                row.name(), row.gender(), row.gradeCode(), row.address(), row.parentName(),
                row.parentPhone(), row.school(), row.remark());
        studentService.update(teacherId, existing.id(), update);
        StudentDetailVO detail = studentService.detail(teacherId, existing.id());
        Map<Long, StudentPriceVO> currentPrices = new HashMap<>();
        if (detail.prices() != null) {
            for (StudentPriceVO price : detail.prices()) {
                currentPrices.put(price.subjectId(), price);
            }
        }
        if (row.prices() == null) {
            return;
        }
        for (PriceItemRequest item : row.prices()) {
            if (item == null || item.subjectId() == null || item.unitPrice() == null) {
                throw BizException.param("prices", "收费标准项不能为空");
            }
            if (currentPrices.containsKey(item.subjectId())) {
                studentService.updatePrice(teacherId, existing.id(), item.subjectId(),
                        new StudentPriceUpdateRequest(item.unitPrice()));
            } else {
                studentSubjectService.addSubject(teacherId, existing.id(),
                        new StudentSubjectAddRequest(item.subjectId(), item.unitPrice()));
            }
        }
    }

    private List<StudentListItemVO> findMatches(Long teacherId, StudentCreateRequest row) {
        String wantedName = row.name() == null ? "" : row.name().trim();
        String wantedPhone = normalizePhone(row.parentPhone());
        List<StudentListItemVO> matches = new ArrayList<>();
        for (int page = 1; page <= 100; page++) {
            PageResult<StudentListItemVO> result = studentService.page(teacherId,
                    StudentQuery.of(wantedName, null, null, page, 100));
            if (result.list() == null || result.list().isEmpty()) {
                break;
            }
            for (StudentListItemVO item : result.list()) {
                if (wantedName.equals(item.name()) && wantedPhone.equals(normalizePhone(item.parentPhone()))) {
                    matches.add(item);
                }
            }
            if ((long) page * 100 >= result.total()) {
                break;
            }
        }
        return matches;
    }

    private static String keyOf(StudentCreateRequest row) {
        return (row.name() == null ? "" : row.name().trim()) + "|" + normalizePhone(row.parentPhone());
    }

    private static String normalizePhone(String phone) {
        return phone == null ? "" : phone.trim();
    }
}
