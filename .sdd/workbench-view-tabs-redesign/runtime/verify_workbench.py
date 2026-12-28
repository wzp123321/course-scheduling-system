# -*- coding: utf-8 -*-
"""教师工作台改版：真实 Chrome + Vite 页面走查（API 用 Playwright 路由模拟）。

运行：
  C:/Users/wanzh/.workbuddy/binaries/python/envs/default/Scripts/python.exe verify_workbench.py

被测页面来自 http://127.0.0.1:5173/workbench（Vite 开发服务器）。
数据由本脚本的 MockServer 提供，不写数据库、不调用真实后端写接口。
"""
import calendar
import json
import os
import re
import sys
from urllib.parse import parse_qs, urlparse

from playwright.sync_api import sync_playwright

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

BASE = "http://127.0.0.1:5173/"
OUT = os.path.dirname(os.path.abspath(__file__))
SHOTS = os.path.join(OUT, "shots")
CHROME = r"C:/Program Files/Google/Chrome/Application/chrome.exe"
TODAY = "2026-12-25"
MONTH = "2026-12"
PREV_MONTH = "2026-11"
TEACHER = {
    "id": 1,
    "phone": "13800138000",
    "name": "林老师",
    "city": "北京",
    "profileCompleted": True,
    "lastLoginAt": None,
    "createdAt": "2026-01-01 00:00:00",
}
SUBJECTS = [
    {"id": 1, "name": "语文", "enabled": True},
    {"id": 2, "name": "数学", "enabled": True},
]


def shift_month(month, delta):
    y, m = map(int, month.split("-"))
    value = y * 12 + (m - 1) + delta
    return f"{value // 12:04d}-{value % 12 + 1:02d}"


def make_lesson(
    lid,
    date,
    student,
    status="PENDING",
    operable=True,
    start="09:00",
    end="10:00",
    actual=None,
    short=0,
    makeup=False,
    subject_id=None,
):
    labels = {
        "PENDING": "待上课",
        "COMPLETED": "已完成",
        "PARTIAL": "部分上课",
        "LEAVE": "已请假",
    }
    sid = subject_id if subject_id is not None else (1 if lid % 2 else 2)
    return {
        "lessonId": lid,
        "studentId": 300 + lid,
        "studentName": student,
        "subjectId": sid,
        "subjectName": "语文" if sid == 1 else "数学",
        "lessonDate": date,
        "slotName": "上午",
        "slotStart": start,
        "slotEnd": end,
        "plannedMinutes": 60,
        "actualMinutes": actual,
        "shortMinutes": short,
        "status": status,
        "statusLabel": labels.get(status, status),
        "pausedPending": False,
        "isMakeup": makeup,
        "billId": None,
        "operable": operable,
    }


def make_todo(tid, name, amount=8000, month=PREV_MONTH, day=18):
    return {
        "id": tid,
        "studentId": 800 + tid,
        "studentName": name,
        "sourceLessonId": 9000 + tid,
        "sourceMonth": month,
        "sourceLessonDate": f"{month}-{day:02d}",
        "subjectId": 1,
        "subjectName": "语文",
        "shortMinutes": 15,
        "plannedMinutes": 60,
        "amount": amount,
        "status": "PENDING",
        "statusLabel": "未挂账",
        "processedAt": None,
        "remark": "",
        "createdAt": "2026-12-01 10:00:00",
    }


def make_bill(bill_id, student, month, paid_date, amount, item_count):
    return {
        "id": bill_id,
        "month": month,
        "studentId": 300 + bill_id,
        "studentName": student,
        "totalAmount": amount,
        "status": "PAID",
        "statusLabel": "已收",
        "paidDate": paid_date,
        "remark": "2026 年 12 月课时费",
        "items": [
            {
                "id": bill_id * 10,
                "subjectId": 1,
                "subjectName": "语文",
                "itemType": "NEW",
                "itemTypeLabel": "新课",
                "sourceMonth": month,
                "lessonCount": item_count,
                "unitPrice": 12000,
                "subtotal": amount,
            }
        ],
        "deductionTotal": 0,
        "deductions": [],
        "createdAt": "2026-12-01 10:00:00",
        "updatedAt": "2026-12-06 10:00:00",
    }


def default_fixture():
    today_lessons = [
        make_lesson(101, TODAY, "张三", "COMPLETED", False, "08:00", "09:00", actual=60),
        make_lesson(102, TODAY, "李四", "PARTIAL", False, "09:00", "10:00", actual=45, short=15),
        make_lesson(103, TODAY, "王五", "PENDING", True, "10:00", "11:00"),
        make_lesson(104, TODAY, "赵六", "PENDING", True, "11:00", "12:00"),
    ]
    old_pending = [
        make_lesson(105 + i, f"{MONTH}-{24 - i:02d}", f"待补学生{i + 1:02d}", "PENDING", True)
        for i in range(8)
    ]
    taught = [
        make_lesson(
            113 + i,
            f"{MONTH}-{16 - i:02d}",
            f"已学学生{i + 1:02d}",
            "COMPLETED",
            False,
            actual=60,
        )
        for i in range(12)
    ]
    month_lessons = today_lessons + old_pending + taught
    missed = [
        make_lesson(
            201 + i,
            f"{PREV_MONTH}-{28 - i:02d}",
            f"漏点学生{i + 1:02d}",
            "PENDING",
            True,
            makeup=(i % 4 == 0),
        )
        for i in range(12)
    ]
    bills = [
        make_bill(501, "张三", "2026-11", "2026-12-05", 108000, 9),
        make_bill(502, "李四", "2026-12", "2026-12-12", 60000, 5),
        make_bill(503, "王五", "2026-12", "2026-12-18", 66000, 5),
    ]
    names = [
        "张明", "李晴", "王浩", "赵敏", "陈晨", "刘洋", "周宁",
        "吴桐", "郑悦", "孙可", "张悦", "钱进", "冯远", "褚禾",
    ]
    statuses = [
        "ACTIVE", "ACTIVE", "PAUSED", "ACTIVE", "ACTIVE", "CLOSED", "ACTIVE",
        "PAUSED", "ACTIVE", "ACTIVE", "ACTIVE", "WITHDRAWN", "ACTIVE", "ACTIVE",
    ]
    status_labels = {"ACTIVE": "在读", "PAUSED": "暂停", "CLOSED": "结课", "WITHDRAWN": "退课"}
    students = []
    for i, name in enumerate(names):
        is_two = i % 3 == 0
        last = None if statuses[i] == "WITHDRAWN" else f"2026-12-{18 - i:02d}"
        last_status = None if last is None else ("PARTIAL" if i % 4 == 0 else "COMPLETED")
        students.append(
            {
                "id": i + 1,
                "name": name,
                "status": statuses[i],
                "statusLabel": status_labels[statuses[i]],
                "prices": (
                    [
                        {"subjectId": 1, "subjectName": "语文", "unitPrice": 12000},
                        {"subjectId": 2, "subjectName": "数学", "unitPrice": 15000},
                    ]
                    if is_two
                    else [{"subjectId": 1, "subjectName": "语文", "unitPrice": 13000}]
                ),
                "lastLessonDate": last,
                "lastLessonStatus": last_status,
                "lastLessonStatusLabel": (
                    None if last_status is None else ("部分上课" if last_status == "PARTIAL" else "已完成")
                ),
            }
        )
    return {
        "overview": {
            "date": TODAY,
            "month": MONTH,
            "stats": {"todayLessonCount": 4, "monthPendingCount": 10, "todoCount": 4, "missedCount": 12},
            "todayLessons": today_lessons,
            "todos": [
                make_todo(701, "张三", 8000),
                make_todo(702, "李四", 10000),
                make_todo(703, "王五", 12000),
                make_todo(704, "赵六", 6000),
            ],
        },
        "monthLessons": month_lessons,
        "missed": missed,
        "bills": bills,
        "students": students,
        "summary": {
            "month": MONTH,
            "taughtCount": 14,
            "scheduledCount": 24,
            "partialCount": 1,
            "receivedAmount": 234000,
            "receivedCount": 3,
            "trend": [
                {"month": "2026-07", "taughtCount": 9, "receivedAmount": 140000},
                {"month": "2026-08", "taughtCount": 12, "receivedAmount": 190000},
                {"month": "2026-09", "taughtCount": 11, "receivedAmount": 180000},
                {"month": "2026-10", "taughtCount": 13, "receivedAmount": 210000},
                {"month": "2026-11", "taughtCount": 12, "receivedAmount": 200000},
                {"month": MONTH, "taughtCount": 14, "receivedAmount": 234000},
            ],
        },
    }


def attendance_fixture():
    rows = [
        make_lesson(401, "2026-12-01", "张三", "COMPLETED", False, "09:00", "10:00", actual=60),
        make_lesson(402, "2026-12-02", "李四", "PARTIAL", False, "09:00", "10:00", actual=45, short=15),
        make_lesson(403, "2026-12-03", "王五", "PENDING", True, "09:00", "10:00"),
    ]
    items = []
    for row in rows:
        items.append(
            {
                "lesson": {
                    "id": row["lessonId"],
                    "studentId": row["studentId"],
                    "studentName": row["studentName"],
                    "subjectName": row["subjectName"],
                    "lessonDate": row["lessonDate"],
                    "slotName": "上午",
                    "slotStart": "09:00:00",
                    "slotEnd": "10:00:00",
                    "plannedMinutes": 60,
                    "actualMinutes": row["actualMinutes"],
                    "shortMinutes": row["shortMinutes"],
                    "status": row["status"],
                    "statusLabel": row["statusLabel"],
                    "pausedPending": False,
                    "originType": "NEW",
                    "isMakeup": False,
                },
                "reason": {"state": "NONE", "type": None, "typeLabel": None, "detail": None, "attachments": []},
                "relatedDeferredLessonId": None,
                "originalDate": None,
                "makeup": None,
                "actorName": None,
                "operatedAt": None,
                "action": None,
                "actionLabel": None,
            }
        )
    return {
        "month": MONTH,
        "today": TODAY,
        "slots": [{"key": "上午|09:00:00|10:00:00", "slotName": "上午", "slotStart": "09:00:00", "slotEnd": "10:00:00"}],
        "lessons": items,
        "deferrals": {
            "items": [],
            "currentPendingCount": 0,
            "currentScheduledCount": 0,
            "historyPendingCount": 0,
            "historyPendingMonths": [],
        },
        "summary": {
            "completedCount": 1,
            "partialCount": 1,
            "leaveCount": 0,
            "pausedPendingCount": 0,
            "waitingCount": 1,
            "attendedCount": 2,
            "notAttendedCount": 1,
            "actualMinutes": 105,
            "shortMinutes": 15,
            "makeupAttendedCount": 0,
        },
    }


class MockServer:
    def __init__(self):
        self.data = default_fixture()
        self.calls = []

    def reset(self):
        self.data = default_fixture()
        self.calls = []

    def count(self, path, **query):
        total = 0
        for call in self.calls:
            if call["path"] != path:
                continue
            if all(query.get(key) == call["query"].get(key) for key in query):
                total += 1
        return total

    def last(self, path):
        found = [call for call in self.calls if call["path"] == path]
        return found[-1] if found else None

    def install(self, page):
        def handler(route):
            req = route.request
            url = urlparse(req.url)
            path = url.path
            qs = parse_qs(url.query)
            self.calls.append({"method": req.method, "path": path, "query": qs})

            def q(name, default=None):
                return qs.get(name, [default])[0]

            def page_of(items):
                try:
                    p = max(1, int(q("page", "1") or "1"))
                    s = max(1, int(q("size", "10") or "10"))
                except ValueError:
                    p, s = 1, 10
                return p, s, items[(p - 1) * s : p * s]

            body = None
            if path == "/api/teachers/me":
                body = TEACHER
            elif path == "/api/meta/enums":
                body = {}
            elif path == "/api/subjects":
                body = SUBJECTS
            elif path == "/api/agent/status":
                route.fulfill(
                    status=200,
                    content_type="application/json",
                    body=json.dumps({"code": 42401, "message": "教师助手暂未启用", "data": None}, ensure_ascii=False),
                )
                return
            elif path == "/api/workbench/overview":
                body = self.data["overview"]
            elif path == "/api/workbench/month-lessons":
                lessons = list(self.data["monthLessons"])
                if q("month", MONTH) != MONTH:
                    lessons = []
                sid = q("subjectId")
                if sid and sid != "0":
                    lessons = [row for row in lessons if row["subjectId"] == int(sid)]
                p, s, rows = page_of(lessons)
                body = {
                    "month": q("month", MONTH),
                    "subjectId": int(sid) if sid and sid != "0" else None,
                    "total": len(lessons),
                    "page": p,
                    "size": s,
                    "weeklyCounts": [],
                    "lessons": rows,
                }
            elif path == "/api/workbench/missed-lessons":
                p, s, rows = page_of(self.data["missed"])
                body = {"month": PREV_MONTH, "total": len(self.data["missed"]), "page": p, "size": s, "lessons": rows}
            elif path == "/api/workbench/month-summary":
                month = q("month", MONTH)
                if month == MONTH:
                    body = self.data["summary"]
                else:
                    trend = [
                        {"month": shift_month(month, delta), "taughtCount": 0, "receivedAmount": 0}
                        for delta in range(-5, 1)
                    ]
                    body = {
                        "month": month,
                        "taughtCount": 0,
                        "scheduledCount": 0,
                        "partialCount": 0,
                        "receivedAmount": 0,
                        "receivedCount": 0,
                        "trend": trend,
                    }
            elif path == "/api/workbench/attendance":
                body = attendance_fixture()
            elif path == "/api/workbench/students":
                rows = list(self.data["students"])
                keyword = (q("keyword", "") or "").strip()
                status = q("status", "") or ""
                if keyword:
                    rows = [row for row in rows if keyword in row["name"]]
                if status:
                    rows = [row for row in rows if row["status"] == status]
                p, s, page_rows = page_of(rows)
                body = {"list": page_rows, "total": len(rows), "page": p, "size": s}
            elif path == "/api/bills/paid-month":
                month = q("month", MONTH)
                rows = [row for row in self.data["bills"] if (row["paidDate"] or "").startswith(month + "-")]
                p, s, page_rows = page_of(rows)
                body = {
                    "month": month,
                    "total": len(rows),
                    "totalAmount": sum(row["totalAmount"] for row in rows),
                    "page": p,
                    "size": s,
                    "bills": page_rows,
                }
            elif re.fullmatch(r"/api/bills/\d+", path):
                bill_id = int(path.rsplit("/", 1)[1])
                bill = next((row for row in self.data["bills"] if row["id"] == bill_id), None)
                if bill is None:
                    body = None
                else:
                    body = dict(bill, operationLogs=[])
            elif re.fullmatch(r"/api/students/\d+", path):
                student_id = int(path.rsplit("/", 1)[1])
                student = next((row for row in self.data["students"] if row["id"] == student_id), None)
                if student is None:
                    body = None
                else:
                    body = {
                        **student,
                        "gender": "M",
                        "genderLabel": "男",
                        "gradeCode": "G5",
                        "gradeLabel": "五年级",
                        "parentName": "家长" + student["name"][0],
                        "parentPhone": "13800000000",
                        "school": "实验小学",
                        "address": "北京市海淀区",
                        "remark": "",
                        "createdAt": "2026-01-01 10:00:00",
                        "updatedAt": "2026-12-01 10:00:00",
                        "courses": [
                            {
                                "id": student["id"] * 10,
                                "subjectId": 1,
                                "subjectName": "语文",
                                "status": "ACTIVE",
                                "statusLabel": "在读",
                                "round": 1,
                                "createdAt": "2026-01-01 10:00:00",
                            }
                        ],
                        "summary": {
                            "taughtCount": 12,
                            "completedCount": 10,
                            "partialCount": 2,
                            "pendingCount": 3,
                            "pausedPendingCount": 0,
                            "deferredPendingCount": 0,
                            "liveLessonCount": 15,
                        },
                    }
            elif re.fullmatch(r"/api/lessons/\d+", path):
                lid = int(path.rsplit("/", 1)[1])
                pool = (
                    self.data["overview"]["todayLessons"]
                    + self.data["monthLessons"]
                    + self.data["missed"]
                )
                found = next((row for row in pool if row["lessonId"] == lid), None)
                body = dict(found, note=None, operationLogs=[]) if found else None
            elif path in ("/api/lessons", "/api/bills", "/api/refunds", "/api/operation-logs"):
                body = {"list": [], "total": 0, "page": 1, "size": 20}
            elif path.endswith("/operation-logs"):
                body = {"list": [], "total": 0, "page": 1, "size": 20}
            else:
                body = {}

            route.fulfill(
                status=200,
                content_type="application/json",
                body=json.dumps({"code": 0, "message": "ok", "data": body}, ensure_ascii=False),
            )

        page.route(lambda url: urlparse(url).path.startswith("/api/"), handler)


def start_page(browser, mock, width=1440, height=900):
    ctx = browser.new_context(viewport={"width": width, "height": height})
    ctx.add_init_script(
        """
        localStorage.setItem('css.auth', JSON.stringify({
          token: 'mock-jwt-token',
          teacher: {id:1, phone:'13800138000', name:'林老师', city:'北京',
                    profileCompleted:true, lastLoginAt:null, createdAt:'2026-01-01 00:00:00'}
        }));
        """
    )
    page = ctx.new_page()
    errors = []
    page.on("console", lambda m: errors.append("console." + m.type + ": " + m.text) if m.type == "error" else None)
    page.on("pageerror", lambda e: errors.append("pageerror: " + str(e)))
    mock.install(page)
    return ctx, page, errors


def shot(page, name):
    os.makedirs(SHOTS, exist_ok=True)
    path = os.path.join(SHOTS, name + ".png")
    page.screenshot(path=path, full_page=False)
    return path


def dom_state(page):
    return page.evaluate(
        """() => {
          const q = s => document.querySelectorAll(s).length;
          const txt = s => (document.querySelector(s)?.innerText || '').trim();
          const qtxt = s => [...document.querySelectorAll(s)].map(e => e.innerText.trim().replace(/\\s+/g, ' '));
          const shell = document.querySelector('.wbv-shell');
          const side = document.querySelector('.wbv-side');
          const main = document.querySelector('.wbv-main');
          const acc = document.querySelector('.wbv-account');
          const icon = document.querySelector('.app-switcher-icon');
          const r = el => { if (!el) return null; const b = el.getBoundingClientRect(); return {x:Math.round(b.x),y:Math.round(b.y),w:Math.round(b.width),h:Math.round(b.height)}; };
          return {
            url: location.pathname + location.search,
            viewport: [innerWidth, innerHeight],
            shellBg: shell ? getComputedStyle(shell).backgroundColor : null,
            shellRect: r(shell), sideRect: r(side), mainRect: r(main), accountRect: r(acc),
            mainOverflowX: main ? main.scrollWidth > main.clientWidth + 1 : null,
            docOverflowX: document.documentElement.scrollWidth > innerWidth + 1,
            mainScrollHeight: main?.scrollHeight ?? 0,
            mainClientHeight: main?.clientHeight ?? 0,
            navLabels: qtxt('.wbv-nav .wbv-nav-item'),
            activeNav: txt('.wbv-nav .wbv-nav-item.active'),
            topbarTitle: txt('.wbv-topbar-title'),
            headerTitle: txt('.wbv-head h1'),
            headerSub: txt('.wbv-head .wbv-sub'),
            oldTabs: q('.wb-view-tabs') + q('.el-tabs'),
            switcherIconCount: q('.app-switcher-icon'),
            switcherIconTitle: icon?.getAttribute('title') || null,
            switcherIconAria: icon?.getAttribute('aria-label') || null,
            switcherSegmentedCount: q('.app-switcher'),
            accountName: txt('.wbv-account .u-name'),
            accountText: txt('.wbv-account'),
            todayRows: q('.tl-row'),
            todayActionTexts: qtxt('.tl-row .tl-actions'),
            todayStatuses: qtxt('.tl-status'),
            todayPendingHint: txt('.tl-need'),
            attentionCount: txt('.att-count'),
            attentionRows: qtxt('.att-row'),
            attentionMore: qtxt('.att-more-link'),
            summaryTaught: txt('.wbv-summary-band .wbv-sum-cell:first-child .wbv-sum-value'),
            summaryMoney: txt('.wbv-summary-band .wbv-sum-money'),
            summaryMeta: qtxt('.wbv-summary-band .wbv-sum-meta'),
            trendRows: qtxt('.wbv-history-table tbody tr'),
            detailTabs: qtxt('.wbv-subtabs .wbv-subtab'),
            detailActive: txt('.wbv-subtabs .wbv-subtab.active'),
            detailNote: txt('.wbv-detail-note'),
            monthRows: q('.wbv-detail-panel .ml-table .el-table__body-wrapper tbody tr'),
            monthRowTexts: qtxt('.wbv-detail-panel .ml-table .el-table__body-wrapper tbody tr').slice(0, 3),
            monthPagerText: txt('.wbv-detail-panel .wbv-pager'),
            billRows: q('.wbv-bill-table tbody tr'),
            billRowTexts: qtxt('.wbv-bill-table tbody tr'),
            billPagerText: txt('.wbv-detail-panel .wbv-pager'),
            billNotes: qtxt('.wbv-panel-note, .wbv-bill-note, .wbv-toolbar .wbv-filter-note'),
            attendanceLabel: txt('.attendance-month-label'),
            attendanceCards: q('.attendance-grid .attendance-card'),
            attendanceSummary: qtxt('.attendance-summary-card'),
            studentRows: q('.sd-table tbody tr'),
            studentTableText: txt('.sd-table'),
            studentEmpty: txt('.sd-empty'),
            studentPager: txt('.sd-pager'),
            visibleDialogs: [...document.querySelectorAll('.el-dialog')].filter(e => { const r = e.getBoundingClientRect(); return r.width>0 && r.height>0 && getComputedStyle(e).visibility !== 'hidden'; }).map(e => e.innerText.trim().replace(/\\s+/g,' ').slice(0,160)),
            visibleDrawers: [...document.querySelectorAll('.el-drawer')].filter(e => { const r=e.getBoundingClientRect(); return r.width>0 && r.height>0; }).map(e => e.innerText.trim().replace(/\\s+/g,' ').slice(0,100)),
            drawerRows: q('.wbv-missed-content .el-table__body-wrapper tbody tr'),
            guidedMonthly: q('.wbv-detail-panel .ml-table tr.agent-guided-lesson'),
            guidedText: txt('.wbv-detail-panel .ml-table tr.agent-guided-lesson'),
            guidedIds: [...document.querySelectorAll('.agent-guided-lesson')].map(e=>e.getAttribute('data-lesson-id')),
            drawerVisible: !!document.querySelector('.wbv-missed-content') && !!document.querySelector('.wbv-missed-content')?.getBoundingClientRect().width,
            loadingMasks: [...document.querySelectorAll('.el-loading-mask')].filter(e => getComputedStyle(e).display !== 'none' && e.getBoundingClientRect().width>0).length,
          };
        }"""
    )


def main():
    report = {"base": BASE, "checks": [], "screenshots": [], "errors_workbench": [], "notes": []}

    def record(name, ok, evidence, screenshot=None):
        report["checks"].append({"item": name, "pass": bool(ok), "evidence": evidence})
        if screenshot:
            report["screenshots"].append(screenshot)
        print(("PASS " if ok else "FAIL ") + name + " :: " + json.dumps(evidence, ensure_ascii=False))

    mock = MockServer()
    with sync_playwright() as p:
        browser = p.chromium.launch(executable_path=CHROME, headless=True, args=["--no-sandbox"])
        ctx, page, errors = start_page(browser, mock)
        page.goto(BASE + "workbench", wait_until="networkidle")
        page.wait_for_selector(".tl-row")
        page.wait_for_timeout(250)
        s = dom_state(page)
        shot1 = shot(page, "01-today-1440")

        record(
            "1.默认今日课程：左侧四入口/顶部无旧标签页/今日课表与精简待处理",
            s["url"] == "/workbench"
            and s["navLabels"] == ["今日课程", "月度概况", "月度明细", "学生与课程"]
            and s["activeNav"] == "今日课程"
            and s["topbarTitle"] == "今日课程"
            and s["headerTitle"].startswith("12月25日")
            and s["oldTabs"] == 0
            and s["todayRows"] == 4
            and any("完成" in row for row in s["todayActionTexts"])
            and "待记录" in s["todayPendingHint"]
            and s["attentionCount"] == "24 项"
            and len(s["attentionRows"]) == 6
            and any("本月漏记" in row for row in s["attentionRows"])
            and any("上月漏点" in row for row in s["attentionRows"])
            and any("未挂账退款" in row for row in s["attentionRows"])
            and not errors,
            {
                "url": s["url"],
                "nav": s["navLabels"],
                "todayRows": s["todayRows"],
                "actions": s["todayActionTexts"],
                "attention": s["attentionCount"],
                "attentionRows": s["attentionRows"],
                "errors": errors,
                "docOverflowX": s["docOverflowX"],
                "mainOverflowX": s["mainOverflowX"],
            },
            shot1,
        )

        # 左侧底部身份、唯一图标切换按钮、无旧分段切换
        record(
            "2.底部老师身份 + 唯一图标切换按钮（无文字分段切换）",
            s["switcherIconCount"] == 1
            and s["switcherSegmentedCount"] == 0
            and s["switcherIconTitle"] == "切换到管理后台"
            and s["switcherIconAria"] == "切换到管理后台"
            and "林老师" in s["accountText"]
            and s["accountRect"] and s["sideRect"] and s["accountRect"]["x"] >= s["sideRect"]["x"] - 1
            and s["accountRect"]["x"] + s["accountRect"]["w"] <= s["sideRect"]["x"] + s["sideRect"]["w"] + 1,
            {
                "iconCount": s["switcherIconCount"],
                "segmentedCount": s["switcherSegmentedCount"],
                "title": s["switcherIconTitle"],
                "aria": s["switcherIconAria"],
                "account": s["accountText"],
                "sideRect": s["sideRect"],
                "accountRect": s["accountRect"],
            },
            shot1,
        )

        # 老师身份菜单仍是真实菜单
        page.locator(".wbv-account .hd-user").click()
        page.wait_for_timeout(250)
        menu_text = page.locator(".el-dropdown-menu").inner_text() if page.locator(".el-dropdown-menu").count() else ""
        page.keyboard.press("Escape")
        page.wait_for_timeout(150)
        record("3.老师身份菜单保留修改密码/退出登录", "修改密码" in menu_text and "退出登录" in menu_text, {"menu": menu_text})

        # 今日：打开完成弹窗（不提交）
        first_operable = page.locator(".tl-row").filter(has=page.get_by_role("button", name="完成", exact=True)).first
        first_operable.get_by_role("button", name="完成", exact=True).click()
        page.wait_for_timeout(350)
        dialog_state = dom_state(page)
        shot_dialog = shot(page, "02-complete-dialog")
        record(
            "4.今日课的「完成」仍打开原有办理弹窗",
            len(dialog_state["visibleDialogs"]) >= 1 and any("完成" in t for t in dialog_state["visibleDialogs"]),
            {"dialogs": dialog_state["visibleDialogs"]},
            shot_dialog,
        )
        page.keyboard.press("Escape")
        page.wait_for_timeout(350)

        # 今日：未挂账退款打开确认弹窗
        todo_row = page.locator(".att-row").filter(has_text="未挂账退款").first
        todo_row.click()
        page.wait_for_timeout(350)
        confirm_state = dom_state(page)
        record(
            "5.「未挂账退款」仍打开原有确认弹窗，不绕过确认",
            len(confirm_state["visibleDialogs"]) >= 1 and any("转账" in t or "退款" in t for t in confirm_state["visibleDialogs"]),
            {"dialogs": confirm_state["visibleDialogs"]},
        )
        page.keyboard.press("Escape")
        page.wait_for_timeout(350)

        # 今日：上月漏点抽屉
        page.locator(".att-row").filter(has_text="上月漏点").first.click()
        page.wait_for_timeout(400)
        missed_state = dom_state(page)
        shot_missed = shot(page, "03-missed-drawer")
        record(
            "6.「上月漏点」抽屉沿用补记列表与分页，并有完成/部分上课/请假入口",
            missed_state["drawerVisible"]
            and missed_state["drawerRows"] == 10
            and any("上月漏点补记" in drawer for drawer in missed_state["visibleDrawers"])
            and page.locator(".wbv-missed-content").get_by_role("button", name="完成", exact=True).count() >= 1
            and page.locator(".wbv-missed-content").get_by_role("button", name="部分上课", exact=True).count() >= 1
            and page.locator(".wbv-missed-content").get_by_role("button", name="请假", exact=True).count() >= 1,
            {"drawerRows": missed_state["drawerRows"], "drawers": missed_state["visibleDrawers"], "pager": missed_state["studentPager"]},
            shot_missed,
        )
        page.locator(".el-drawer__close-btn").first.click()
        page.wait_for_timeout(350)

        # 从今日待处理进入本月课程明细
        page.locator(".att-more-link").filter(has_text="查看本月").first.click()
        page.wait_for_timeout(500)
        page.wait_for_selector(".ml-table .el-table__body-wrapper tbody tr")
        course_state = dom_state(page)
        shot_course = shot(page, "04-detail-course-1440")
        record(
            "7.「查看本月」进入课程明细：默认按所选月加载 10 条/页，计数与三标签可见",
            course_state["url"] == "/workbench?view=detail-course"
            and course_state["detailActive"] == "课程明细 24"
            and course_state["detailTabs"][1].startswith("收费明细 3")
            and course_state["detailTabs"][2] == "上课情况"
            and course_state["monthRows"] == 10
            and "共 24 条 · 第 1 页" in course_state["monthPagerText"]
            and mock.last("/api/workbench/month-lessons")["query"].get("month") == [MONTH]
            and mock.last("/api/workbench/month-lessons")["query"].get("size") == ["10"]
            and course_state["topbarTitle"] == "月度明细 · 课程明细",
            {
                "tabs": course_state["detailTabs"],
                "rows": course_state["monthRows"],
                "pager": course_state["monthPagerText"],
                "firstRows": course_state["monthRowTexts"],
            },
            shot_course,
        )

        # 课程明细翻页真实请求 page=2 / page=3
        page.locator(".wbv-detail-panel .wbv-page-btn[aria-label='下一页']").click()
        page.wait_for_timeout(450)
        page2 = dom_state(page)
        page.locator(".wbv-detail-panel .wbv-page-btn[aria-label='下一页']").click()
        page.wait_for_timeout(450)
        page3 = dom_state(page)
        shot_page3 = shot(page, "05-detail-course-page3-1440")
        record(
            "8.课程明细分页翻页到第2/3页，末页4条并禁用下一页",
            page2["monthRows"] == 10
            and "第 2 页" in page2["monthPagerText"]
            and page3["monthRows"] == 4
            and "第 3 页" in page3["monthPagerText"]
            and page.locator(".wbv-detail-panel .wbv-page-btn[aria-label='下一页']").is_disabled()
            and mock.last("/api/workbench/month-lessons")["query"].get("page") == ["3"],
            {"page2Rows": page2["monthRows"], "page3Rows": page3["monthRows"], "pager": page3["monthPagerText"]},
            shot_page3,
        )

        # 收费明细
        page.get_by_role("tab", name=re.compile("收费明细")).click()
        page.wait_for_timeout(500)
        page.wait_for_selector(".wbv-bill-table tbody tr")
        bills = dom_state(page)
        shot_bills = shot(page, "06-detail-bills-1440")
        record(
            "9.收费明细按收款日期展示：账单月份独立成列，合计来自全部匹配收费单",
            bills["url"] == "/workbench?view=detail-bill"
            and bills["billRows"] == 3
            and "共 3 笔 · 合计 ¥2,340" in bills["billPagerText"]
            and any("收款日期在 2026年12月 的已收收费单" in note for note in bills["billNotes"])
            and any("张三" in t and "2026-11" in t and "2026-12-05" in t for t in bills["billRowTexts"])
            and any("李四" in t and "2026-12" in t and "2026-12-12" in t for t in bills["billRowTexts"])
            and mock.count("/api/bills/paid-month", month=[MONTH]) >= 1,
            {"rows": bills["billRows"], "rowTexts": bills["billRowTexts"], "pager": bills["billPagerText"], "notes": bills["billNotes"]},
            shot_bills,
        )

        # 打开原有收费单详情（只读）
        page.locator(".wbv-bill-table .wbv-row-link").first.click()
        page.wait_for_timeout(500)
        bill_dialog = dom_state(page)
        shot_bill_dialog = shot(page, "07-bill-detail-dialog")
        record(
            "10.收费单「查看」打开既有只读详情，不发写请求",
            any("收费单详情" in t for t in bill_dialog["visibleDialogs"])
            and mock.count("/api/bills/501") == 1
            and all(call["method"] == "GET" for call in mock.calls),
            {"dialogs": bill_dialog["visibleDialogs"], "bills501Calls": mock.count("/api/bills/501")},
            shot_bill_dialog,
        )
        page.keyboard.press("Escape")
        page.wait_for_timeout(350)

        # 上课情况：保留旧能力并带入所选月份
        page.get_by_role("tab", name="上课情况", exact=True).click()
        page.wait_for_selector(".attendance-grid .attendance-card")
        page.wait_for_timeout(300)
        attendance = dom_state(page)
        shot_attendance = shot(page, "08-detail-attendance-1440")
        record(
            "11.月度明细保留「上课情况」，沿用原网格并按所选月份 2026-12 请求",
            attendance["url"] == "/workbench?view=detail-attendance"
            and attendance["detailActive"] == "上课情况"
            and attendance["attendanceLabel"] == "2026-12 上课情况"
            and attendance["attendanceCards"] == 3
            and len(attendance["attendanceSummary"]) >= 5
            and mock.last("/api/workbench/attendance")["query"].get("month") == [MONTH],
            {"label": attendance["attendanceLabel"], "cards": attendance["attendanceCards"], "summary": attendance["attendanceSummary"]},
            shot_attendance,
        )

        # 月度概况
        page.locator(".wbv-nav .wbv-nav-item").filter(has_text="月度概况").click()
        page.wait_for_selector(".wbv-history-table tbody tr")
        page.wait_for_timeout(250)
        overview = dom_state(page)
        shot_overview = shot(page, "09-overview-1440")
        record(
            "12.月度概况：已上14节/实收¥2,340，6个月对照表且没有明细大表",
            overview["url"] == "/workbench?view=overview"
            and overview["topbarTitle"] == "月度概况"
            and "14" in overview["summaryTaught"]
            and "2,340" in overview["summaryMoney"]
            and any("已排 24 节" in t and "部分上课 1 节" in t for t in overview["summaryMeta"])
            and any("3 笔已收" in t for t in overview["summaryMeta"])
            and len(overview["trendRows"]) == 6
            and overview["trendRows"][0].startswith("2026-12")
            and overview["trendRows"][-1].startswith("2026-07")
            and overview["monthRows"] == 0
            and overview["billRows"] == 0
            and mock.last("/api/workbench/month-summary")["query"].get("month") == [MONTH],
            {
                "taught": overview["summaryTaught"],
                "money": overview["summaryMoney"],
                "meta": overview["summaryMeta"],
                "trendRows": overview["trendRows"],
                "bodyOverflowX": overview["mainOverflowX"],
            },
            shot_overview,
        )

        # 概况切换月份并发新请求
        before = mock.count("/api/workbench/month-summary")
        page.locator(".wbv-head .wbv-month-nav[aria-label='上个月']").click()
        page.wait_for_timeout(500)
        shifted = dom_state(page)
        shot_shifted = shot(page, "10-overview-prev-month-1440")
        record(
            "13.月度概况切换月份：按月重新查询，趋势窗口随之切换",
            mock.count("/api/workbench/month-summary") == before + 1
            and mock.last("/api/workbench/month-summary")["query"].get("month") == ["2026-11"]
            and len(shifted["trendRows"]) == 6
            and shifted["trendRows"][0].startswith("2026-11")
            and shifted["trendRows"][-1].startswith("2026-06")
            and "2026年11月" in shifted["headerTitle"],
            {
                "calls": mock.count("/api/workbench/month-summary"),
                "lastQuery": mock.last("/api/workbench/month-summary")["query"],
                "heading": shifted["headerTitle"],
                "lastTrend": shifted["trendRows"][-1] if shifted["trendRows"] else None,
            },
            shot_shifted,
        )
        page.locator(".wbv-head .wbv-month-nav[aria-label='下个月']").click()
        page.wait_for_timeout(500)

        # 从概况进入课程明细后切换学科筛选（真实发 subjectId）
        page.get_by_role("button", name=re.compile("查看本月明细")).click()
        page.wait_for_selector(".ml-table .el-table__body-wrapper tbody tr")
        page.wait_for_timeout(250)
        select = page.locator(".wbv-toolbar .el-select").first
        select.click()
        page.wait_for_timeout(250)
        page.locator(".el-select-dropdown__item").filter(has_text="语文").click()
        page.wait_for_timeout(450)
        filtered = dom_state(page)
        last_call = mock.last("/api/workbench/month-lessons")
        count_subject1 = sum(1 for row in default_fixture()["monthLessons"] if row["subjectId"] == 1)
        record(
            "14.课程明细按学科筛选：携带 subjectId 重新查询，列表与总数同步",
            last_call["query"].get("subjectId") == ["1"]
            and "共 12 节" in filtered["detailNote"] + page.locator(".wbv-toolbar").inner_text()
            and "共 12 条 · 第 1 页" in filtered["monthPagerText"]
            and count_subject1 == 12,
            {"lastQuery": last_call["query"], "pager": filtered["monthPagerText"], "toolbar": page.locator(".wbv-toolbar").inner_text().replace("\n", " ")},
        )

        # 学生与课程目录
        page.locator(".wbv-nav .wbv-nav-item").filter(has_text="学生与课程").click()
        page.wait_for_selector(".sd-table tbody tr")
        page.wait_for_timeout(250)
        students = dom_state(page)
        shot_students = shot(page, "11-students-1440")
        record(
            "15.学生与课程目录：首屏10条/共14人，含学科、分项收费、最近已上、状态与操作",
            students["url"] == "/workbench?view=students"
            and students["topbarTitle"] == "学生与课程"
            and students["studentRows"] == 10
            and "共 14 位" in students["studentPager"]
            and "张明" in students["studentTableText"]
            and "语文" in students["studentTableText"]
            and "¥120 / 节" in students["studentTableText"]
            and "12月18日" in students["studentTableText"]
            and "已完成" in students["studentTableText"]
            and "查看档案" in students["studentTableText"]
            and "排课" in students["studentTableText"]
            and "复课" in students["studentTableText"]
            and mock.last("/api/workbench/students")["query"].get("size") == ["10"],
            {
                "rows": students["studentRows"],
                "pager": students["studentPager"],
                "rowText": students["studentTableText"][:280],
                "mainOverflowX": students["mainOverflowX"],
            },
            shot_students,
        )

        # 搜索姓名（输入后防抖请求）
        search_input = page.get_by_placeholder("搜索学生姓名")
        search_input.fill("张")
        page.wait_for_timeout(600)
        page.wait_for_function("document.querySelectorAll('.sd-table tbody tr').length === 2")
        searched = dom_state(page)
        shot_search = shot(page, "12-students-search-zhang")
        record(
            "16.学生姓名搜索：防抖查询会携带 keyword，总数与列表同步为2位",
            mock.last("/api/workbench/students")["query"].get("keyword") == ["张"]
            and searched["studentRows"] == 2
            and "张明" in searched["studentTableText"]
            and "张悦" in searched["studentTableText"]
            and "李晴" not in searched["studentTableText"],
            {"query": mock.last("/api/workbench/students")["query"], "rows": searched["studentRows"], "pager": searched["studentPager"]},
            shot_search,
        )

        # 打开真实档案抽屉（既有 StudentDetailDrawer）
        first_row = page.locator(".sd-table tbody tr").first
        first_row.get_by_role("button", name="查看档案").click()
        page.wait_for_timeout(650)
        drawer_state = dom_state(page)
        shot_profile = shot(page, "13-student-profile-drawer")
        profile_text = page.locator(".stu-drawer").inner_text() if page.locator(".stu-drawer").count() else ""
        record(
            "17.「查看档案」打开既有学生详情抽屉，真实读取详情与课次 tab",
            any("张明" in drawer for drawer in drawer_state["visibleDrawers"])
            and "张明" in profile_text
            and mock.count("/api/students/1") == 1
            and mock.count("/api/lessons") >= 1,
            {"drawerCount": len(drawer_state["visibleDrawers"]), "profileText": profile_text[:180]},
            shot_profile,
        )
        page.keyboard.press("Escape")
        page.wait_for_timeout(400)

        # 状态筛选
        search_input = page.get_by_placeholder("搜索学生姓名")
        search_input.fill("")
        page.wait_for_timeout(600)
        status_select = page.locator(".sd-status-select").first
        status_select.click()
        page.wait_for_timeout(250)
        page.locator(".el-select-dropdown__item").filter(has_text="暂停").last.click()
        page.wait_for_timeout(500)
        paused = dom_state(page)
        shot_paused = shot(page, "14-students-paused")
        record(
            "18.学生状态筛选：选「暂停」带 status=PAUSED 查询，只剩暂停学生",
            mock.last("/api/workbench/students")["query"].get("status") == ["PAUSED"]
            and paused["studentRows"] == 2
            and "王浩" in paused["studentTableText"]
            and "吴桐" in paused["studentTableText"]
            and "张明" not in paused["studentTableText"],
            {
                "query": mock.last("/api/workbench/students")["query"],
                "rows": paused["studentRows"],
                "pager": paused["studentPager"],
                "tableText": paused["studentTableText"][:300],
            },
            shot_paused,
        )

        # 学生分页（清掉筛选，回到全部14人，再翻到第2页4条）
        status_select = page.locator(".sd-status-select").first
        status_select.click()
        page.wait_for_timeout(250)
        page.locator(".el-select-dropdown__item").filter(has_text="全部状态").last.click()
        page.wait_for_timeout(500)
        page.locator(".sd-pager .sd-page-btn[aria-label='下一页']").click()
        page.wait_for_timeout(500)
        student_page2 = dom_state(page)
        record(
            "19.学生目录分页：第2页4条并禁用下一页",
            student_page2["studentRows"] == 4
            and "第 2 页" in student_page2["studentPager"]
            and page.locator(".sd-pager .sd-page-btn[aria-label='下一页']").is_disabled()
            and mock.last("/api/workbench/students")["query"].get("page") == ["2"],
            {"rows": student_page2["studentRows"], "pager": student_page2["studentPager"]},
        )

        # 记录工作台全部流程的错误：应为空
        record("20.工作台五个视图走查期间无 console.error / pageerror", not errors, {"errors": errors})
        report["errors_workbench"] = list(errors)

        # 图标切到管理后台，管理端仍保留两段切换；再切回工作台
        before_path = page.url
        page.locator(".app-switcher-icon").click()
        page.wait_for_url(re.compile(r"/admin/"))
        page.wait_for_timeout(500)
        admin_url = page.url
        admin_seg = page.locator(".app-switcher").count()
        admin_icon = page.locator(".app-switcher-icon").count()
        admin_labels = page.locator(".app-switcher button").all_inner_texts() if admin_seg else []
        shot_admin = shot(page, "15-admin-switcher")
        record(
            "21.工作台底部唯一图标真实切到管理后台，管理端仍是原两段切换",
            admin_url != before_path
            and "/admin/" in admin_url
            and admin_seg == 1
            and admin_icon == 0
            and [x.strip() for x in admin_labels] == ["工作台", "管理后台"],
            {"before": before_path, "after": admin_url, "segmented": admin_seg, "icon": admin_icon, "labels": admin_labels},
            shot_admin,
        )
        if admin_seg:
            page.locator(".app-switcher button").filter(has_text="工作台").click()
            page.wait_for_url(re.compile(r"/workbench(?:\?|$)"))
            page.wait_for_timeout(500)
            back_url = page.url
            back_nav = page.locator(".wbv-nav .wbv-nav-item").count()
            record(
                "22.管理端切回工作台是真实导航，侧栏重新出现",
                "/workbench" in back_url and back_nav == 4,
                {"url": back_url, "navCount": back_nav},
            )

        # 助手引导直达月度明细行（113 是本月较早日期，不在今日课表中）
        page.goto(BASE + "workbench?intent=daily&lessonId=113&date=2026-12-16", wait_until="networkidle")
        page.wait_for_selector(".wbv-detail-panel .ml-table tr.agent-guided-lesson")
        page.wait_for_timeout(300)
        guided = dom_state(page)
        shot_guided = shot(page, "16-guided-monthly")
        record(
            "23.助手月度引导仍定位到课程明细目标行，并清理 intent 参数",
            guided["url"] == "/workbench?view=detail-course"
            and guided["guidedMonthly"] == 1
            and "已学学生01" in guided["guidedText"]
            and "12月16日" in guided["guidedText"]
            and "第 2 页" in guided["monthPagerText"]
            and guided["detailActive"] == "课程明细 24",
            {
                "url": guided["url"],
                "guidedRows": guided["guidedMonthly"],
                "guidedText": guided["guidedText"],
                "pager": guided["monthPagerText"],
                "active": guided["detailActive"],
            },
            shot_guided,
        )

        # 1440 下检查滚动宽度；再给 1100 窄桌面截一张，验证布局不横向溢出
        page.set_viewport_size({"width": 1100, "height": 800})
        page.wait_for_timeout(300)
        narrow = dom_state(page)
        shot_narrow = shot(page, "17-narrow-1100")
        record(
            "24.1100px 窄桌面：侧栏与内容不横向溢出，课程明细仍可读",
            not narrow["docOverflowX"] and narrow["mainOverflowX"] is False,
            {"docOverflowX": narrow["docOverflowX"], "mainOverflowX": narrow["mainOverflowX"], "mainRect": narrow["mainRect"], "sideRect": narrow["sideRect"]},
            shot_narrow,
        )

        ctx.close()
        browser.close()

    failed = [c["item"] for c in report["checks"] if not c["pass"]]
    report["failed"] = failed
    report["passed"] = len(report["checks"]) - len(failed)
    report["total"] = len(report["checks"])
    report_path = os.path.join(OUT, "report.json")
    with open(report_path, "w", encoding="utf-8") as f:
        json.dump(report, f, ensure_ascii=False, indent=2)
    print("\nRESULT passed=%d total=%d failed=%s" % (report["passed"], report["total"], failed))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
