# -*- coding: utf-8 -*-
"""生成备课排课系统 v1.0（css_ 新表）演示数据 SQL（追加式，ID 从 100 起，按教师隔离）。

用法：python docs/seed/generate_demo_data.py <teacherId> > docs/seed/demo_data.sql
例：  python docs/seed/generate_demo_data.py 2 > docs/seed/demo_data.sql

数据归属：所有带 teacher_id 的表（lesson/bill/course/operation_log/refund/
refund_pending/slot/attachment）写入指定 teacherId；无 teacher_id 的表
（student/student_price/lesson_note/bill_item/bill_deduction/refund_item）
通过父记录反查归属。时段 ID 用 200+ 避免与其他教师冲突。
"""
import sys
from collections import defaultdict

sys.stdout.reconfigure(encoding="utf-8")

TEACHER_ID = int(sys.argv[1]) if len(sys.argv) > 1 else 1

SLOTS = {
    200: ("上午", "09:00:00", "10:30:00", 90),
    201: ("下午", "14:00:00", "15:30:00", 90),
    202: ("晚上", "18:30:00", "20:00:00", 90),
    203: ("清晨", "07:30:00", "08:30:00", 60),
    204: ("周末上午", "10:00:00", "11:30:00", 90),
    205: ("周末下午", "15:00:00", "16:30:00", 90),
}
SLOT_IDS = [200, 201, 202, 203, 204, 205]
MONTH_DAYS = {"2026-11": 30, "2026-12": 31, "2027-01": 31}
TODAY = "2026-12-28"

rows = defaultdict(list)
used = defaultdict(set)
_next_id = defaultdict(lambda: 1000)


def nid(table):
    v = _next_id[table]
    _next_id[table] += 1
    return v


def esc(s):
    return "'" + str(s).replace("\\", "\\\\").replace("'", "''") + "'"


def val(x):
    return "NULL" if x is None else (esc(x) if isinstance(x, str) else str(x))


def add(table, **kw):
    renamed = {
        {"created_at": "create_time", "updated_at": "update_time"}.get(k, k): v
        for k, v in kw.items()
    }
    rows[table].append(renamed)
    return renamed


def alloc(month, slot_id, pool):
    for d in pool:
        if (d, slot_id) not in used[month]:
            used[month].add((d, slot_id))
            return d, slot_id
    for sid in SLOT_IDS:
        if sid == slot_id:
            continue
        for d in pool:
            if (d, sid) not in used[month]:
                used[month].add((d, sid))
                return d, sid
    raise RuntimeError("no free cell for %s" % month)


def day_pool(month, part):
    if part == "past":
        return ["%s-%02d" % (month, d) for d in range(1, 23)]
    if part == "future":
        return ["%s-%02d" % (month, d) for d in range(23, MONTH_DAYS[month] + 1)]
    if part == "today":
        return [TODAY]
    return ["%s-%02d" % (month, d) for d in range(1, MONTH_DAYS[month] + 1)]


def log(teacher_id, student_id, object_type, object_id, action, frm, to, remark,
        created_at, extra=None, source="web-admin"):
    add("operation_log", id=nid("operation_log"), teacher_id=teacher_id,
        student_id=student_id, object_type=object_type, object_id=object_id,
        action=action, from_status=frm, to_status=to, remark=remark,
        extra=extra, actor_id=teacher_id, source_client=source, created_at=created_at)


def note(lesson_id, content, homework, feedback, created_at):
    add("lesson_note", id=nid("lesson_note"), lesson_id=lesson_id,
        content=content, homework=homework, feedback=feedback,
        created_at=created_at, updated_at=created_at)


def make_lesson(student_id, course_id, month, date, slot_id, status,
                origin="NEW", origin_id=None, bill_id=None, chargeable=True,
                paused=0, dstate=None, damount=0, remark="", price=20000,
                with_note=False, created_at=None):
    name, start, end, minutes = SLOTS[slot_id]
    actual = None
    short = 0
    if status == "COMPLETED":
        actual, short = minutes, 0
    elif status == "PARTIAL":
        actual = minutes // 2
        short = minutes - actual
    lid = nid("lesson")
    add("lesson", id=lid, teacher_id=TEACHER_ID, student_id=student_id, course_id=course_id,
        lesson_date=date, slot_id=slot_id, slot_name=name, slot_start=start,
        slot_end=end, planned_minutes=minutes, actual_minutes=actual,
        short_minutes=short, status=status, bill_id=bill_id, origin_type=origin,
        origin_lesson_id=origin_id, paused_pending=paused, deduction_state=dstate,
        deduction_amount=damount, belong_month=month, remark=remark,
        created_at=created_at or (date + " 08:00:00") if date else (month + "-01 08:00:00"),
        updated_at=created_at or (date + " 08:00:00") if date else (month + "-01 08:00:00"))
    if with_note and status in ("COMPLETED", "PARTIAL"):
        note(lid, "第 %d 讲：课文精读与文言实词梳理" % (abs(hash(lid)) % 12 + 1),
             "完成课后练习第 1–3 题，背诵重点段落",
             "课堂状态良好，笔记需再工整些", date + " 21:00:00")
    log(TEACHER_ID, student_id, "LESSON", lid, "LESSON_CREATE", None, "PENDING",
        "排课新增", created_at or (date + " 08:01:00") if date else (month + "-01 08:01:00"))
    return lid


def make_bill(student_id, month, status, price, paid_date=None, remark=""):
    bid = nid("bill")
    add("bill", id=bid, teacher_id=TEACHER_ID, student_id=student_id, month=month,
        total_amount=0, status=status, paid_date=paid_date, remark=remark,
        created_at=month + "-01 09:00:00", updated_at=month + "-01 09:00:00")
    log(TEACHER_ID, student_id, "BILL", bid, "BILL_GENERATE", None, "UNPAID",
        "排课保存后生成收费单", month + "-01 09:00:01")
    if status == "PAID":
        log(TEACHER_ID, student_id, "BILL", bid, "BILL_MARK_PAID", "UNPAID", "PAID",
            remark or "收款确认", paid_date + " 16:00:00" if paid_date else month + "-05 16:00:00")
    return bid


def finalize_bill(bid, extra_items=None, deductions=None):
    items = [i for i in rows["bill_item"] if i["bill_id"] == bid]
    for it in (extra_items or []):
        items.append(it)
    for it in items:
        add("bill_item", **it)
    for d in (deductions or []):
        add("bill_deduction", **d)
    item_total = sum(i["subtotal"] for i in items)
    ded_total = sum(d["deduction_amount"] for d in deductions or [])
    total = max(0, item_total - ded_total)
    for b in rows["bill"]:
        if b["id"] == bid:
            b["total_amount"] = total
    return total


def normal_item(bid, month, count, price):
    return dict(id=nid("bill_item"), bill_id=bid, subject_id=1, item_type="NORMAL",
                source_month=month, lesson_count=count, unit_price=price,
                subtotal=count * price, created_at=month + "-01 09:00:02",
                updated_at=month + "-01 09:00:02")


def prior_item(bid, source_month, count, price):
    return dict(id=nid("bill_item"), bill_id=bid, subject_id=1, item_type="PRIOR_MONTH",
                source_month=source_month, lesson_count=count, unit_price=price,
                subtotal=count * price, created_at=bid and "2027-01-01 09:00:03",
                updated_at="2027-01-01 09:00:03")


def deduction(bid, lesson_id, student_id, source_month, short, planned, amount):
    return dict(id=nid("bill_deduction"), bill_id=bid, lesson_id=lesson_id,
                student_id=student_id, subject_id=1, source_month=source_month,
                short_minutes=short, planned_minutes=planned,
                deduction_amount=amount, created_at="2027-01-01 09:00:04",
                updated_at="2027-01-01 09:00:04")


STUDENT_NAMES = [
    "王皓", "陈雨桐", "李思远", "赵梓涵", "刘子墨", "周予安", "吴嘉怡", "徐一诺",
    "孙浩然", "马欣妍", "朱晨曦", "胡若溪", "郭明轩", "何静怡", "高梓萱", "林沐阳",
    "罗可欣", "郑书瑶", "梁俊熙", "谢雨欣", "宋佳宁", "唐子涵", "韩乐言", "冯思齐",
]
GRADES = ["PRIMARY_3", "PRIMARY_4", "PRIMARY_5", "PRIMARY_6", "JUNIOR_1",
          "JUNIOR_2", "JUNIOR_3", "SENIOR_1", "SENIOR_2", "SENIOR_3"]
PRICES = [20000, 18000, 22000, 25000, 20000, 20000, 18000, 22000]

# ---------------------------------------------------------------- 学生 / 课程 / 单价
for i, name in enumerate(STUDENT_NAMES):
    sid = 100 + i
    status = "ACTIVE"
    if 116 <= sid <= 118:
        status = "PAUSED"
    elif sid == 120:
        status = "CLOSED"
    elif sid >= 121:
        status = "WITHDRAWN"
    price = 24000 if sid == 119 else PRICES[i % len(PRICES)]
    add("student", id=sid, name=name, gender="MALE" if i % 2 == 0 else "FEMALE",
        grade_code=GRADES[i % len(GRADES)], address="上海市浦东新区世纪大道 %d 号" % (100 + i * 7),
        parent_name=name[0] + "女士" if i % 2 else name[0] + "先生",
        parent_phone="138%08d" % (10000000 + i), school="上海市第 %d 中学" % (i + 1),
        remark=("暂停中，恢复后顺延补课" if status == "PAUSED" else
                "结课学员" if status == "CLOSED" else
                "复课学员，按新单价重收" if sid == 119 else
                "退课结算完成" if status == "WITHDRAWN" else ""),
        status=status, created_at="2026-11-01 10:00:00", updated_at="2026-12-20 10:00:00")
    add("student_price", id=sid, student_id=sid, subject_id=1, unit_price=price,
        created_at="2026-11-01 10:00:00", updated_at="2026-12-01 10:00:00")
    course_status = "CLOSED" if status in ("CLOSED", "WITHDRAWN") or sid == 119 else "ACTIVE"
    add("course", id=sid, teacher_id=TEACHER_ID, student_id=sid, subject_id=1,
        status=course_status, round=1, created_at="2026-11-01 10:00:00",
        updated_at="2026-12-20 10:00:00")
    log(TEACHER_ID, sid, "STUDENT", sid, "STUDENT_CREATE", None, "ACTIVE", "建档",
        "2026-11-01 10:00:01")
    if status == "PAUSED":
        log(TEACHER_ID, sid, "STUDENT", sid, "STUDENT_PAUSE", "ACTIVE", "PAUSED",
            "学生暂停，未上课次挂起", "2026-12-19 15:00:00")
    if status == "CLOSED":
        log(TEACHER_ID, sid, "STUDENT", sid, "STUDENT_CLOSE", "ACTIVE", "CLOSED",
            "课程结课", "2026-11-30 18:00:00")
    if status == "WITHDRAWN":
        log(TEACHER_ID, sid, "STUDENT", sid, "STUDENT_WITHDRAW", "ACTIVE", "WITHDRAWN",
            "退课结算", "2026-12-20 18:00:00")
    if sid == 119:
        log(TEACHER_ID, sid, "STUDENT", sid, "STUDENT_WITHDRAW", "ACTIVE", "WITHDRAWN",
            "第一轮退课", "2026-11-28 18:00:00")
        log(TEACHER_ID, sid, "STUDENT", sid, "STUDENT_REOPEN", "WITHDRAWN", "ACTIVE",
            "复课，新建第二轮课程，单价 240 元/节", "2026-12-02 10:00:00")

add("course", id=124, teacher_id=TEACHER_ID, student_id=119, subject_id=1,
    status="ACTIVE", round=2, created_at="2026-12-02 10:00:00",
    updated_at="2026-12-02 10:00:00")

for sid, (name, start, end, order) in [
    (200, ("上午", "09:00:00", "10:30:00", 1)),
    (201, ("下午", "14:00:00", "15:30:00", 2)),
    (202, ("晚上", "18:30:00", "20:00:00", 3)),
    (203, ("清晨", "07:30:00", "08:30:00", 4)),
    (204, ("周末上午", "10:00:00", "11:30:00", 5)),
    (205, ("周末下午", "15:00:00", "16:30:00", 6)),
]:
    add("slot", id=sid, teacher_id=TEACHER_ID, name=name, start_time=start, end_time=end,
        sort_order=order, created_at="2026-12-01 09:00:00", updated_at="2026-12-01 09:00:00")

# ---------------------------------------------------------------- 常规在读学员 100–115
for i in range(16):
    sid = 100 + i
    cid = sid
    price = PRICES[i % len(PRICES)]
    # ---- 2026-11 账单：4 节，1 节部分上课（折价次月入账）
    b11 = make_bill(sid, "2026-11", "PAID", price, "2026-11-28", "11 月收费已收")
    partial11 = None
    for k in range(4):
        slot = SLOT_IDS[(i + k) % len(SLOT_IDS)]
        date, slot = alloc("2026-11", slot, day_pool("2026-11", "all"))
        status = "COMPLETED"
        if k == 1:
            status = "PARTIAL"
        if sid in (100, 101, 102) and k == 3:
            status = "PENDING"  # 上月漏点
        lid = make_lesson(sid, cid, "2026-11", date, slot, status,
                          bill_id=b11, chargeable=True, with_note=(status != "PENDING"))
        if status == "PARTIAL":
            partial11 = lid
    finalize_bill(b11, [normal_item(b11, "2026-11", 4, price)])

    # ---- 2026-12 账单：4 节（1 完成 / 1 部分 / 2 待上）
    b12 = make_bill(sid, "2026-12", "PAID" if i % 3 == 0 else "UNPAID", price,
                    "2026-12-20" if i % 3 == 0 else None,
                    "12 月收费已收" if i % 3 == 0 else "")
    partial12 = None
    lesson12 = []
    for k in range(4):
        slot = SLOT_IDS[(i + k) % len(SLOT_IDS)]
        part = "today" if (sid in (100, 101, 102) and k == 2) else ("past" if k < 2 else "future")
        date, slot = alloc("2026-12", slot, day_pool("2026-12", part))
        status = "COMPLETED" if k == 0 else ("PARTIAL" if k == 1 else "PENDING")
        lid = make_lesson(sid, cid, "2026-12", date, slot, status,
                          bill_id=b12, chargeable=True, with_note=(status != "PENDING"))
        lesson12.append(lid)
        if status == "PARTIAL":
            partial12 = lid
    ded12 = [deduction(b12, partial11, sid, "2026-11", 45, 90, price // 2)]
    finalize_bill(b12, [normal_item(b12, "2026-12", 4, price)], ded12)
    for b in rows["bill"]:
        if b["id"] == b11:
            pass
    # 11 月部分上课折价已在 12 月账单入账
    for l in rows["lesson"]:
        if l["id"] == partial11:
            l["deduction_state"] = "BILLED"
            l["deduction_amount"] = price // 2

    # ---- 2027-01 账单：4 节待上
    b01 = make_bill(sid, "2027-01", "UNPAID", price)
    for k in range(4):
        slot = SLOT_IDS[(i + k) % len(SLOT_IDS)]
        date, slot = alloc("2027-01", slot, day_pool("2027-01", "all"))
        make_lesson(sid, cid, "2027-01", date, slot, "PENDING",
                    bill_id=b01, chargeable=True)
    ded01 = [deduction(b01, partial12, sid, "2026-12", 45, 90, price // 2)]
    items01 = [normal_item(b01, "2027-01", 4, price)]
    if i == 4:  # 已收后加课：往月补计
        d, slot = alloc("2026-12", SLOT_IDS[1], day_pool("2026-12", "future"))
        make_lesson(sid, cid, "2026-12", d, slot, "PENDING", bill_id=None,
                    chargeable=False, remark="已收后新加，bill_id 留空待往月补计")
        items01.append(prior_item(b01, "2026-12", 1, price))
    finalize_bill(b01, items01, ded01)
    for l in rows["lesson"]:
        if l["id"] == partial12:
            l["deduction_state"] = "BILLED"
            l["deduction_amount"] = price // 2

    # ---- 特殊场景
    if i == 0:  # 调课链
        old = lesson12[2]
        for l in rows["lesson"]:
            if l["id"] == old:
                l["status"] = "RESCHEDULED"
                l["remark"] = "调至 2026-12-26 下午 14:00-15:30"
        new_date, new_slot = alloc("2026-12", SLOT_IDS[1], day_pool("2026-12", "future"))
        new_id = make_lesson(sid, cid, "2026-12", new_date, new_slot, "PENDING",
                             origin="RESCHEDULE", origin_id=old, bill_id=b12,
                             chargeable=False, remark="调课生成")
        log(TEACHER_ID, sid, "LESSON", old, "LESSON_RESCHEDULE", "PENDING", "RESCHEDULED",
            "调至 %s 下午" % new_date, "2026-12-18 11:00:00")
    elif i == 1:  # 请假 → 顺延待排 → 顺延补课（完整链）
        leave = lesson12[2]
        for l in rows["lesson"]:
            if l["id"] == leave:
                l["status"] = "LEAVE"
                l["remark"] = "请假，已挂顺延待排"
        defer_date = None
        defer_id = make_lesson(sid, cid, "2026-12", defer_date, SLOT_IDS[1], "DEFERRED_PENDING",
                               origin="DEFER", origin_id=leave, bill_id=b12,
                               chargeable=False, remark="由请假生成顺延待排")
        log(TEACHER_ID, sid, "LESSON", leave, "LESSON_LEAVE", "PENDING", "LEAVE",
            "请假", "2026-12-19 12:00:00")
        log(TEACHER_ID, sid, "LESSON", defer_id, "LESSON_DEFER_PENDING", None,
            "DEFERRED_PENDING", "生成顺延待排", "2026-12-19 12:00:01")
        makeup_date, makeup_slot = alloc("2027-01", SLOT_IDS[2], day_pool("2027-01", "all"))
        make_lesson(sid, cid, "2027-01", makeup_date, makeup_slot, "PENDING",
                    origin="MAKEUP", origin_id=defer_id, bill_id=b12,
                    chargeable=False, remark="顺延补课，不重复收费")
        for l in rows["lesson"]:
            if l["id"] == defer_id:
                l["status"] = "DEFERRED_SCHEDULED"
                l["remark"] = "补至 %s 晚上 18:30-20:00" % makeup_date
        log(TEACHER_ID, sid, "LESSON", defer_id, "LESSON_MAKEUP_ARCHIVE", "DEFERRED_PENDING",
            "DEFERRED_SCHEDULED", "顺延补课归档", "2026-12-20 10:00:00")
        log(TEACHER_ID, sid, "LESSON", nid("dummy") - 1, "LESSON_MAKEUP_APPLY", None,
            "PENDING", "顺延补课新建", "2026-12-20 10:00:01")
    elif i == 2:  # 请假 → 顺延待排（未补，留在待补池）
        leave = lesson12[2]
        for l in rows["lesson"]:
            if l["id"] == leave:
                l["status"] = "LEAVE"
                l["remark"] = "请假，待下月排课补上"
        defer_id = make_lesson(sid, cid, "2026-12", None, SLOT_IDS[1], "DEFERRED_PENDING",
                               origin="DEFER", origin_id=leave, bill_id=b12,
                               chargeable=False, remark="顺延待补，跨月挂账")
        log(TEACHER_ID, sid, "LESSON", leave, "LESSON_LEAVE", "PENDING", "LEAVE",
            "请假", "2026-12-19 12:00:00")
        log(TEACHER_ID, sid, "LESSON", defer_id, "LESSON_DEFER_PENDING", None,
            "DEFERRED_PENDING", "生成顺延待排", "2026-12-19 12:00:01")
    elif i == 3:  # 未计费课次取消（可取消）
        d, slot = alloc("2027-01", SLOT_IDS[2], day_pool("2027-01", "all"))
        lid = make_lesson(sid, cid, "2027-01", d, slot, "CANCELLED", bill_id=None,
                          chargeable=False, remark="草稿阶段取消排课")
        log(TEACHER_ID, sid, "LESSON", lid, "LESSON_CANCEL", "PENDING", "CANCELLED",
            "取消排课", "2026-12-18 14:00:00")
    elif i == 5:  # 收款撤销留痕
        log(TEACHER_ID, sid, "BILL", b12, "BILL_MARK_PAID", "UNPAID", "PAID",
            "误收先标记", "2026-12-19 16:00:00")
        log(TEACHER_ID, sid, "BILL", b12, "BILL_REVOKE_PAID", "PAID", "UNPAID",
            "撤销收款", "2026-12-20 09:30:00", '{"originalPaidDate":"2026-12-19"}')

# ---------------------------------------------------------------- 今日课程：确保 12-22 有 3 节待上课
for l in rows["lesson"]:
    if l["lesson_date"] == TODAY and l["status"] in ("LEAVE", "RESCHEDULED"):
        l["status"] = "PENDING"
        l["remark"] = "今日待上课"

# ---------------------------------------------------------------- 暂停学员 116–118
for sid in (116, 117, 118):
    cid = sid
    price = PRICES[(sid - 100) % len(PRICES)]
    b11 = make_bill(sid, "2026-11", "PAID", price, "2026-11-28", "11 月收费已收")
    for k in range(2):
        slot = SLOT_IDS[k % len(SLOT_IDS)]
        d, slot = alloc("2026-11", slot, day_pool("2026-11", "all"))
        make_lesson(sid, cid, "2026-11", d, slot, "COMPLETED", bill_id=b11,
                    chargeable=True, with_note=True)
    finalize_bill(b11, [normal_item(b11, "2026-11", 2, price)])

    b12 = make_bill(sid, "2026-12", "PAID", price, "2026-12-18", "12 月收费已收，暂停不退款")
    p12 = None
    for k in range(5):
        slot = SLOT_IDS[k % len(SLOT_IDS)]
        part = "past" if k < 3 else "future"
        d, slot = alloc("2026-12", slot, day_pool("2026-12", part))
        status = "PARTIAL" if k == 1 else ("COMPLETED" if k < 3 else "PENDING")
        lid = make_lesson(sid, cid, "2026-12", d, slot, status, bill_id=b12,
                          chargeable=True, paused=(1 if k >= 3 else 0),
                          with_note=(status != "PENDING"),
                          remark="暂停待排，不退款" if k >= 3 else "")
        if status == "PARTIAL":
            p12 = lid
    finalize_bill(b12, [normal_item(b12, "2026-12", 5, price)])
    if p12:
        for l in rows["lesson"]:
            if l["id"] == p12:
                l["deduction_state"] = "PENDING"
                l["deduction_amount"] = price // 2
        log(TEACHER_ID, sid, "LESSON", p12, "LESSON_PARTIAL", "PENDING", "PARTIAL",
            "部分上课，少上折价待入账", "2026-12-15 21:00:00")
    log(TEACHER_ID, sid, "LESSON", b12, "LESSON_PAUSE_PENDING", "PENDING", "PENDING",
        "学生暂停，未上课次挂起", "2026-12-19 15:00:01")

# ---------------------------------------------------------------- 复课学员 119
b11 = make_bill(119, "2026-11", "PAID", 20000, "2026-11-28", "第一轮收费")
for k in range(3):
    slot = SLOT_IDS[k % len(SLOT_IDS)]
    d, slot = alloc("2026-11", slot, day_pool("2026-11", "all"))
    make_lesson(119, 119, "2026-11", d, slot,
                "COMPLETED" if k < 2 else "CANCELLED", bill_id=b11,
                chargeable=(k < 2), with_note=(k < 2),
                remark="" if k < 2 else "退课作废")
finalize_bill(b11, [normal_item(b11, "2026-11", 2, 20000)])
log(TEACHER_ID, 119, "LESSON", nid("dummy") - 1, "LESSON_WITHDRAW_CANCEL", "PENDING",
    "CANCELLED", "退课作废", "2026-11-28 18:00:01")
rid = nid("refund")
add("refund", id=rid, teacher_id=TEACHER_ID, student_id=119, bill_id=b11, total_amount=20000,
    status="REFUNDED", refund_date="2026-11-30", remark="退课整退，1 节未上",
    created_at="2026-11-28 18:01:00", updated_at="2026-11-30 10:00:00")
add("refund_item", id=nid("refund_item"), refund_id=rid, subject_id=1,
    lesson_count=1, unit_price=20000, subtotal=20000, created_at="2026-11-28 18:01:00")
log(TEACHER_ID, 119, "REFUND", rid, "REFUND_GENERATE", None, "PENDING_REFUND",
    "退课结算生成退费单", "2026-11-28 18:01:00")
log(TEACHER_ID, 119, "REFUND", rid, "REFUND_MARK_REFUNDED", "PENDING_REFUND", "REFUNDED",
    "线下转账完成", "2026-11-30 10:00:00")

b12 = make_bill(119, "2026-12", "UNPAID", 24000, None, "复课按新单价")
for k in range(3):
    slot = SLOT_IDS[k % len(SLOT_IDS)]
    d, slot = alloc("2026-12", slot, day_pool("2026-12", "past" if k < 2 else "future"))
    make_lesson(119, 124, "2026-12", d, slot, "COMPLETED" if k < 2 else "PENDING",
                bill_id=b12, chargeable=True, with_note=(k < 2))
finalize_bill(b12, [normal_item(b12, "2026-12", 3, 24000)])

# ---------------------------------------------------------------- 结课学员 120（未挂账退款）
b11 = make_bill(120, "2026-11", "PAID", 20000, "2026-11-28", "11 月收费已收")
for k in range(4):
    slot = SLOT_IDS[k % len(SLOT_IDS)]
    d, slot = alloc("2026-11", slot, day_pool("2026-11", "all"))
    lid = make_lesson(120, 120, "2026-11", d, slot, "PARTIAL", bill_id=b11,
                      chargeable=True, with_note=True)
    for l in rows["lesson"]:
        if l["id"] == lid:
            l["deduction_state"] = "UNBILLED_REFUND"
            l["deduction_amount"] = 10000
    rp_id = nid("refund_pending")
    processed = (k == 3)
    add("refund_pending", id=rp_id, teacher_id=TEACHER_ID, student_id=120, source_lesson_id=lid,
        source_month="2026-11", amount=10000,
        status="PROCESSED" if processed else "PENDING",
        processed_at="2026-12-10 11:00:00" if processed else None,
        remark="线下转账完成" if processed else "次月无收费单，折价转未挂账退款",
        created_at="2026-12-01 09:00:00", updated_at="2026-12-10 11:00:00")
    log(TEACHER_ID, 120, "REFUND_PENDING", rp_id, "REFUND_PENDING_GENERATE", None, "PENDING",
        "少上折价转未挂账退款", "2026-12-01 09:00:01")
    if processed:
        log(TEACHER_ID, 120, "REFUND_PENDING", rp_id, "REFUND_PENDING_PROCESS", "PENDING",
            "PROCESSED", "已线下转账", "2026-12-10 11:00:00")
finalize_bill(b11, [normal_item(b11, "2026-11", 4, 20000)])

# ---------------------------------------------------------------- 退课学员 121–123
withdraw_specs = [
    (121, "PAID", "2026-12-18", "REFUNDED", "2026-12-22"),
    (122, "UNPAID", None, None, None),
    (123, "PAID", "2026-12-19", "PENDING_REFUND", None),
]
for sid, bill_status, paid_date, refund_status, refund_date in withdraw_specs:
    cid = sid
    price = PRICES[(sid - 100) % len(PRICES)]
    b = make_bill(sid, "2026-12", bill_status, price, paid_date,
                  "12 月收费已收" if paid_date else "退课取消")
    attended = 2 if sid == 121 else (0 if sid == 122 else 3)
    total = 4
    for k in range(total):
        slot = SLOT_IDS[k % len(SLOT_IDS)]
        d, slot = alloc("2026-12", slot, day_pool("2026-12", "past" if k < attended else "future"))
        st = "COMPLETED" if k < attended else "CANCELLED"
        lid = make_lesson(sid, cid, "2026-12", d, slot, st, bill_id=b,
                          chargeable=(k < attended), with_note=(k < attended),
                          remark="" if k < attended else "退课作废")
        if st == "CANCELLED":
            log(TEACHER_ID, sid, "LESSON", lid, "LESSON_WITHDRAW_CANCEL", "PENDING",
                "CANCELLED", "退课作废", "2026-12-20 18:00:01")
    if sid == 122:
        for bill in rows["bill"]:
            if bill["id"] == b:
                bill["status"] = "CANCELLED"
                bill["paid_date"] = None
                bill["remark"] = "退课且已上 0 节，收费单取消"
        log(TEACHER_ID, sid, "BILL", b, "BILL_CANCEL", "UNPAID", "CANCELLED",
            "退课取消收费单", "2026-12-20 18:00:02")
        finalize_bill(b)
    else:
        finalize_bill(b, [normal_item(b, "2026-12", attended, price)])
    if refund_status:
        unattended = total - attended
        rid = nid("refund")
        add("refund", id=rid, teacher_id=TEACHER_ID, student_id=sid, bill_id=b,
            total_amount=unattended * price, status=refund_status,
            refund_date=refund_date, remark="退课整退，%d 节未上" % unattended,
            created_at="2026-12-20 18:01:00", updated_at="2026-12-22 10:00:00")
        add("refund_item", id=nid("refund_item"), refund_id=rid, subject_id=1,
            lesson_count=unattended, unit_price=price, subtotal=unattended * price,
            created_at="2026-12-20 18:01:00")
        log(TEACHER_ID, sid, "REFUND", rid, "REFUND_GENERATE", None, "PENDING_REFUND",
            "退课结算生成退费单", "2026-12-20 18:01:00")
        if refund_status == "REFUNDED":
            log(TEACHER_ID, sid, "REFUND", rid, "REFUND_MARK_REFUNDED", "PENDING_REFUND",
                "REFUNDED", "线下转账完成", refund_date + " 10:00:00")

# ---------------------------------------------------------------- 附件（绑定操作记录）
for k in range(3):
    lid = rows["operation_log"][k * 37]["id"]
    add("attachment", id=nid("attachment"), teacher_id=TEACHER_ID, log_id=lid,
        url="/uploads/2026/12/demo-%d.png" % (k + 1),
        original_name="收款凭证 %d.png" % (k + 1),
        content_type="image/png", size_bytes=1024 + k * 512,
        created_at="2026-12-20 16:10:00")

# ---------------------------------------------------------------- 输出 SQL
TABLE_ORDER = ["student", "student_price", "course", "slot", "lesson", "lesson_note",
               "bill", "bill_item", "bill_deduction", "refund", "refund_item",
               "refund_pending", "operation_log", "attachment"]

out = []
out.append("-- 备课排课系统演示数据（追加式，新增 ID 均为 100+）")
out.append("-- 覆盖：8 种课次状态 / 4 种来源 / 3 种折价状态 / 3 种账单状态 /")
out.append("--       退课退费（待退+已退）/ 未挂账退款（待处理+已处理）/ 调课 /")
out.append("--       请假顺延补课 / 暂停待排 / 复课 / 往月补计 / 收款撤销 / 今日课程 / 上月漏点")
out.append("SET NAMES utf8mb4;")
out.append("SET FOREIGN_KEY_CHECKS = 0;")
out.append("-- 注意：不删除 id<100 的数据，避免误删其他教师的数据")
for t in ["attachment", "operation_log", "refund_pending", "refund_item", "refund",
          "bill_deduction", "bill_item", "bill", "lesson_note", "lesson", "slot",
          "course", "student_price", "student"]:
    if t == "slot":
        out.append("DELETE FROM `css_slot` WHERE id >= 200;")
    else:
        out.append("DELETE FROM `css_%s` WHERE id >= 100;" % t)
out.append("SET FOREIGN_KEY_CHECKS = 1;")
out.append("")
for t in TABLE_ORDER:
    if not rows[t]:
        continue
    cols = list(rows[t][0].keys())
    out.append("-- %s: %d rows" % (t, len(rows[t])))
    for r in rows[t]:
        out.append("INSERT INTO `css_%s` (%s) VALUES (%s);" % (
            t, ", ".join("`%s`" % c for c in cols),
            ", ".join(val(r.get(c)) for c in cols)))
    out.append("")
out.append("ALTER TABLE `css_student` AUTO_INCREMENT = 200;")
out.append("ALTER TABLE `css_lesson` AUTO_INCREMENT = 3000;")
out.append("ALTER TABLE `css_bill` AUTO_INCREMENT = 2000;")
out.append("ALTER TABLE `css_operation_log` AUTO_INCREMENT = 3000;")
sys.stdout.write("\n".join(out) + "\n")

summary = {t: len(rows[t]) for t in TABLE_ORDER}
sys.stderr.write(repr(summary) + "\n")
