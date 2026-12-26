# -*- coding: utf-8 -*-
"""Workbench 三视图菜单切换：真实 Chrome 运行时实测与视觉验收（只读，不改产品代码）。

运行：
  C:/Users/wanzh/.workbuddy/binaries/python/envs/default/Scripts/python.exe verify_workbench.py
"""
import json
import os
import re
import time
from urllib.parse import urlparse, parse_qs

from playwright.sync_api import sync_playwright

BASE = "http://localhost:19399/"
OUT = os.path.dirname(os.path.abspath(__file__))
CHROME = r"C:/Program Files/Google/Chrome/Application/chrome.exe"
SRC = r"D:/workspace/private/person-github/course-scheduling-system/course-scheduling-web/src"
TODAY = "2026-12-25"
MONTH = "2026-12"
PREV_MONTH = "2026-11"

TEACHER = {
    "id": 1, "phone": "13800138000", "name": "测试老师", "city": "北京",
    "profileCompleted": True, "lastLoginAt": None, "createdAt": "2026-01-01 00:00:00",
}
SUBJECTS = [{"id": 1, "name": "语文", "enabled": True}, {"id": 2, "name": "数学", "enabled": True}]


def lesson(lid, date, student, status="PENDING", operable=True, start="09:00", end="10:00",
           paused=False, makeup=False, actual=None, short=0, planned=60):
    return {
        "lessonId": lid, "studentId": 100 + lid, "studentName": student,
        "subjectId": 1, "subjectName": "语文", "lessonDate": date,
        "slotName": "第1节", "slotStart": start, "slotEnd": end,
        "plannedMinutes": planned, "actualMinutes": actual, "shortMinutes": short,
        "status": status,
        "statusLabel": {"PENDING": "待上课", "COMPLETED": "已完成", "PARTIAL": "部分上课"}.get(status, status),
        "pausedPending": paused, "isMakeup": makeup, "billId": None, "operable": operable,
    }


def todo(tid, name, amount=12000):
    return {
        "id": tid, "studentId": 500 + tid, "studentName": name, "sourceLessonId": 9000 + tid,
        "sourceMonth": PREV_MONTH, "sourceLessonDate": "2026-11-18", "subjectId": 1, "subjectName": "语文",
        "shortMinutes": 30, "plannedMinutes": 60, "amount": amount, "status": "PENDING",
        "statusLabel": "待处理", "processedAt": None, "remark": "", "createdAt": "2026-11-19 10:00:00",
    }


def default_fixture():
    today_lessons = [
        lesson(101, TODAY, "张三", "COMPLETED", False, "08:00", "09:00", actual=60),
        lesson(102, TODAY, "李四", "PARTIAL", False, "09:00", "10:00", actual=40, short=20),
        lesson(103, TODAY, "王五", "PENDING", True, "10:00", "11:00"),
        lesson(104, TODAY, "赵六", "PENDING", True, "11:00", "12:00"),
    ]
    month_lessons = [today_lessons[0], today_lessons[1], today_lessons[2], today_lessons[3]]
    for i in range(1, 21):
        day = min(24, i + 1)
        d = f"{MONTH}-{day:02d}"
        future = day > 25
        month_lessons.append(lesson(2000 + i, d, f"月度学生{i:02d}", "PENDING", not future,
                                    start=f"{8 + i % 8:02d}:00", end=f"{9 + i % 8:02d}:00"))
    missed_lessons = [
        lesson(3000 + i, f"{PREV_MONTH}-{min(28, i + 1):02d}", f"漏点学生{i:02d}",
               "PENDING", True, start=f"{8 + i % 8:02d}:00", end=f"{9 + i % 8:02d}:00",
               makeup=(i % 4 == 0))
        for i in range(1, 25)
    ]
    todos = [todo(400 + i, f"待办学生{i:02d}", 8000 + i * 1000) for i in range(1, 6)]
    return {
        "overview": {
            "date": TODAY, "month": MONTH,
            "stats": {"todayLessonCount": 4, "monthPendingCount": 7, "todoCount": 5, "missedCount": 24},
            "todayLessons": today_lessons, "todos": todos,
        },
        "month": {"month": MONTH, "subjectId": None, "total": len(month_lessons), "lessons": month_lessons},
        "missed": {"month": PREV_MONTH, "total": len(missed_lessons), "lessons": missed_lessons},
        "lessons": {},  # id -> LessonDetailVO
    }


class MockServer:
    def __init__(self):
        self.data = default_fixture()
        self.calls = []
        self.delay = {}       # url path -> seconds
        self.error = {}       # url path -> (code, message)
        self.swallow = set()  # url path -> abort

    def reset(self):
        self.data = default_fixture()
        self.calls = []
        self.delay = {}
        self.error = {}
        self.swallow = set()

    def install(self, page):
        def handler(route):
            req = route.request
            url = urlparse(req.url)
            path = url.path
            qs = parse_qs(url.query)
            self.calls.append({"method": req.method, "path": path, "query": qs})
            if path in self.swallow:
                route.abort()
                return
            d = self.delay.get(path, 0)
            if d:
                time.sleep(d)
            if path in self.error:
                code, msg = self.error[path]
                route.fulfill(status=200, content_type="application/json",
                              body=json.dumps({"code": code, "message": msg, "data": None}, ensure_ascii=False))
                return
            body = None
            if path == "/api/teachers/me":
                body = TEACHER
            elif path == "/api/meta/enums":
                body = {}
            elif path == "/api/subjects":
                body = SUBJECTS
            elif path == "/api/agent/status":
                route.fulfill(status=200, content_type="application/json",
                              body=json.dumps({"code": 42401, "message": "教师助手暂未启用", "data": None}, ensure_ascii=False))
                return
            elif path == "/api/workbench/overview":
                body = self.data["overview"]
            elif path == "/api/workbench/month-lessons":
                sid = qs.get("subjectId", [None])[0]
                if sid and sid != "0":
                    ls = [l for l in self.data["month"]["lessons"] if l["subjectId"] == int(sid)]
                    body = {"month": MONTH, "subjectId": int(sid), "total": len(ls), "lessons": ls}
                else:
                    body = self.data["month"]
            elif path == "/api/workbench/missed-lessons":
                body = self.data["missed"]
            elif re.fullmatch(r"/api/lessons/\d+", path):
                lid = int(path.rsplit("/", 1)[1])
                detail = self.data["lessons"].get(lid)
                if detail is None:
                    found = next((l for l in self.data["month"]["lessons"] + self.data["missed"]["lessons"]
                                  + self.data["overview"]["todayLessons"] if l["lessonId"] == lid), None)
                    if found:
                        detail = dict(found, note=None, operationLogs=[])
                if detail is None:
                    route.fulfill(status=200, content_type="application/json",
                                  body=json.dumps({"code": 40401, "message": "记录不存在", "data": None}, ensure_ascii=False))
                    return
                body = detail
            else:
                body = {}
            route.fulfill(status=200, content_type="application/json",
                          body=json.dumps({"code": 0, "message": "ok", "data": body}, ensure_ascii=False))
        page.route(lambda url: urlparse(url).path.startswith("/api/"), handler)

    def count(self, path):
        return sum(1 for c in self.calls if c["path"] == path)


def dom_state(page):
    return page.evaluate("""() => {
      const tabs = [...document.querySelectorAll('.wb-view-tabs .el-tabs__item')];
      const active = document.querySelector('.wb-view-tabs .el-tabs__item.is-active');
      const q = s => document.querySelectorAll(s).length;
      const txt = s => (document.querySelector(s)?.innerText || '').trim();
      return {
        tabLabels: tabs.map(t => t.innerText.trim().replace(/\\s+/g, ' ')),
        activeTab: active ? active.innerText.trim().replace(/\\s+/g, ' ') : null,
        metrics: q('.wb-metrics'),
        elCard: q('.wb-metric-card.el-card'),
        elStatistic: q('.wb-metric-card .el-statistic'),
        elProgress: q('.wb-metric-card .el-progress'),
        todayPanel: q('.timeline-card'),
        todoPanel: q('.todo-card'),
        subjectBar: q('.subject-bar'),
        missedTip: q('.missed-tip'),
        monthTable: q('.subject-bar ~ .el-table'),
        missedTable: q('.missed-tip ~ .el-table'),
        primaryButtons: [...document.querySelectorAll('.wb-metric-actions .el-button--primary')].map(b => b.innerText.trim()),
        nonLinkPrimary: [...document.querySelectorAll('button.el-button--primary')].filter(b => !b.classList.contains('is-link')).map(b => b.innerText.trim()),
        statValues: [...document.querySelectorAll('.wb-metric-card .el-statistic__number')].map(e => e.innerText.trim()),
        statTexts: [...document.querySelectorAll('.wb-metric-card .el-statistic')].map(e => e.innerText.replace(/\\s+/g, '')),
        progressText: txt('.wb-metric-value'),
        todayRows: q('.timeline-card .tl-item'),
        todoRows: q('.todo-card .todo-row'),
        todoMore: txt('.todo-more'),
        viewErrors: [...document.querySelectorAll('.wb-view-error')].map(e => e.innerText.trim()),
        loadingMasks: q('.el-loading-mask'),
        dialogs: [...document.querySelectorAll('.el-overlay')].filter(o => getComputedStyle(o).display !== 'none').length,
        tabContentScrollTop: document.querySelector('.el-tabs__content')?.scrollTop ?? 0,
        guidedRows: q('.agent-guided-lesson'),
        guidedTableRows: q('tr.agent-guided-lesson'),
        scrollTop: document.querySelector('.wb-page')?.scrollTop ?? 0,
        docScrollWidth: document.documentElement.scrollWidth,
        innerWidth: window.innerWidth,
        pageScrollWidth: document.querySelector('.wb-page')?.scrollWidth ?? 0,
        pageClientWidth: document.querySelector('.wb-page')?.clientWidth ?? 0,
        headerScrollWidth: document.querySelector('.wb-header')?.scrollWidth ?? 0,
        headerClientWidth: document.querySelector('.wb-header')?.clientWidth ?? 0,
        url: location.pathname + location.search,
      };
    }""")


def start_page(browser, mock, viewport=None, guide_track=False):
    ctx = browser.new_context(viewport=viewport or {"width": 1440, "height": 900})
    ctx.add_init_script("""
      localStorage.setItem('css.auth', JSON.stringify({
        token: 'mock-jwt-token',
        teacher: {id:1, phone:'13800138000', name:'测试老师', city:'北京',
                  profileCompleted:true, lastLoginAt:null, createdAt:'2026-01-01 00:00:00'}
      }));
      window.__scrollCalls = [];
      const orig = Element.prototype.scrollIntoView;
      Element.prototype.scrollIntoView = function(...args) {
        const c = document.querySelector('.el-tabs__content');
        const w = document.querySelector('.el-table__body-wrapper');
        window.__scrollCalls.push({tag: this.tagName, cls: this.className,
          lessonId: this.getAttribute('data-lesson-id'), args: JSON.stringify(args),
          rowRect: {w: Math.round(this.getBoundingClientRect().width), h: Math.round(this.getBoundingClientRect().height)},
          contentScrollHeight: c?.scrollHeight, contentClientHeight: c?.clientHeight,
          bodyWrapperHeight: w?.scrollHeight});
        return orig.apply(this, args);
      };
    """)
    page = ctx.new_page()
    errors = []
    page.on("console", lambda m: errors.append("console." + m.type + ": " + m.text) if m.type == "error" else None)
    page.on("pageerror", lambda e: errors.append("pageerror: " + str(e)))
    mock.install(page)
    return ctx, page, errors


def shot(page, name):
    p = os.path.join(OUT, name + ".png")
    page.screenshot(path=p, full_page=False)
    return p


def visible_in_viewport(page, selector):
    return page.evaluate("""sel => {
      const el = document.querySelector(sel);
      if (!el) return {found:false};
      const r = el.getBoundingClientRect();
      return {found:true, top:Math.round(r.top), bottom:Math.round(r.bottom),
        vh:window.innerHeight, inViewport: r.top >= 0 && r.bottom <= window.innerHeight};
    }""", selector)


def main():
    report = {"base": BASE, "chrome": CHROME, "checks": [], "screenshots": []}
    mock = MockServer()

    def record(name, ok, evidence, screenshot=None):
        report["checks"].append({"item": name, "pass": bool(ok), "evidence": evidence})
        if screenshot:
            report["screenshots"].append(screenshot)
        print(("PASS " if ok else "FAIL ") + name + " :: " + json.dumps(evidence, ensure_ascii=False))

    with sync_playwright() as p:
        browser = p.chromium.launch(executable_path=CHROME, headless=True, args=["--no-sandbox"])

        # ---------- 场景 1 & 2：默认进入 + 视图切换 + 懒加载 ----------
        mock.reset()
        ctx, page, errors = start_page(browser, mock)
        page.goto(BASE + "workbench", wait_until="networkidle")
        page.wait_for_selector(".wb-metric-card .el-statistic")
        s1 = dom_state(page)
        shot1 = shot(page, "01-today-populated-1440")
        record("1.默认今日/首次请求/角标/唯一主操作",
               mock.count("/api/workbench/overview") == 1
               and mock.count("/api/workbench/month-lessons") == 0
               and mock.count("/api/workbench/missed-lessons") == 0
               and s1["activeTab"] == "今日 2"
               and s1["tabLabels"] == ["今日 2", "本月排课 —", "上月漏点 24"]
               and s1["metrics"] == 1 and s1["todayPanel"] == 1 and s1["todoPanel"] == 1
               and s1["subjectBar"] == 0 and s1["missedTip"] == 0
               and s1["statTexts"] == ["今日已点/总数2/4", "待办5笔"] and s1["progressText"] == "50%"
               and s1["todayRows"] == 4 and s1["todoRows"] == 3
               and s1["tabLabels"][0].split()[-1] == str(s1["todayRows"] - 2)
               and s1["nonLinkPrimary"] == ["处理今日课程"]
               and not errors,
               {"overview": mock.count("/api/workbench/overview"),
                "month": mock.count("/api/workbench/month-lessons"),
                "missed": mock.count("/api/workbench/missed-lessons"),
                "tabs": s1["tabLabels"], "active": s1["activeTab"],
                "stats": s1["statTexts"], "progress": s1["progressText"],
                "todayRows": s1["todayRows"], "todoRows": s1["todoRows"],
                "primary": s1["nonLinkPrimary"], "errors": errors}, shot1)

        # 2. 依次点击 本月排课 -> 上月漏点 -> 今日 -> 本月排课
        page.get_by_role("tab", name=re.compile("本月排课")).click()
        page.wait_for_selector(".subject-bar ~ .el-table .el-table__row")
        s_month1 = dom_state(page)
        shot2 = shot(page, "02-month-populated-1440")
        record("2a.切到本月排课（lazy内容替换+角标+首次请求）",
               s_month1["activeTab"] == "本月排课 24" and s_month1["metrics"] == 0
               and s_month1["todayPanel"] == 0 and s_month1["todoPanel"] == 0
               and s_month1["subjectBar"] == 1 and s_month1["missedTip"] == 0
               and mock.count("/api/workbench/month-lessons") == 1
               and mock.count("/api/workbench/overview") == 1,
               {"active": s_month1["activeTab"], "tabs": s_month1["tabLabels"],
                "metrics": s_month1["metrics"], "todayPanel": s_month1["todayPanel"],
                "todoPanel": s_month1["todoPanel"], "subjectBar": s_month1["subjectBar"],
                "monthCalls": mock.count("/api/workbench/month-lessons"),
                "overviewCalls": mock.count("/api/workbench/overview")}, shot2)

        page.get_by_role("tab", name=re.compile("上月漏点")).click()
        page.wait_for_selector(".missed-tip ~ .el-table .el-table__row")
        s_missed1 = dom_state(page)
        shot3 = shot(page, "03-missed-populated-1440")
        record("2b.切到上月漏点（lazy内容替换+角标+首次请求）",
               s_missed1["activeTab"] == "上月漏点 24" and s_missed1["metrics"] == 0
               and s_missed1["todayPanel"] == 0 and s_missed1["todoPanel"] == 0
               and s_missed1["subjectBar"] == 0 and s_missed1["missedTip"] == 1
               and mock.count("/api/workbench/missed-lessons") == 1
               and mock.count("/api/workbench/overview") == 1,
               {"active": s_missed1["activeTab"], "tabs": s_missed1["tabLabels"],
                "metrics": s_missed1["metrics"], "missedTip": s_missed1["missedTip"],
                "missedCalls": mock.count("/api/workbench/missed-lessons"),
                "overviewCalls": mock.count("/api/workbench/overview")}, shot3)

        page.get_by_role("tab", name=re.compile("^今日")).click()
        page.wait_for_selector(".wb-metrics")
        s_back_today = dom_state(page)
        page.get_by_role("tab", name=re.compile("本月排课")).click()
        page.wait_for_selector(".subject-bar")
        s_back_month = dom_state(page)
        record("2c.今日↔月度来回切换不重复请求",
               s_back_today["metrics"] == 1 and s_back_today["todayPanel"] == 1
               and s_back_month["subjectBar"] == 1
               and mock.count("/api/workbench/overview") == 1
               and mock.count("/api/workbench/month-lessons") == 1
               and mock.count("/api/workbench/missed-lessons") == 1
               and not errors,
               {"overview": mock.count("/api/workbench/overview"),
                "month": mock.count("/api/workbench/month-lessons"),
                "missed": mock.count("/api/workbench/missed-lessons"),
                "backTodayMetrics": s_back_today["metrics"], "backMonthBar": s_back_month["subjectBar"],
                "errors": errors})

        # 3. 待办 >3 展开/收起
        page.get_by_role("tab", name=re.compile("^今日")).click()
        page.wait_for_selector(".todo-more")
        before = dom_state(page)
        page.locator(".todo-more button").click()
        after_expand = dom_state(page)
        shot4 = shot(page, "04-todo-expanded-1440")
        page.locator(".todo-more button").click()
        after_collapse = dom_state(page)
        record("3.待办前3条+还有N项展开/收起",
               before["todoRows"] == 3 and before["todoMore"] == "还有 2 项"
               and after_expand["todoRows"] == 5 and after_expand["todoMore"] == "收起"
               and after_collapse["todoRows"] == 3 and after_collapse["todoMore"] == "还有 2 项"
               and before["tabLabels"][2] == after_expand["tabLabels"][2] == after_collapse["tabLabels"][2],
               {"defaultRows": before["todoRows"], "defaultMore": before["todoMore"],
                "expandedRows": after_expand["todoRows"], "expandedMore": after_expand["todoMore"],
                "collapsedRows": after_collapse["todoRows"], "missedBadge": after_collapse["tabLabels"][2]}, shot4)
        ctx.close()

        # ---------- 4. 助手 LESSON_DAILY 引导 ----------
        for label, lid, expect_tab, expected_sel, shotname in [
            ("本月课次", 2018, "本月排课 24", "tr.agent-guided-lesson", "05-guide-month-1440"),
            ("上月漏点", 3018, "上月漏点 24", "tr.agent-guided-lesson", "06-guide-missed-1440"),
        ]:
            mock.reset()
            ctx, page, errors = start_page(browser, mock)
            page.goto(BASE + f"workbench?intent=daily&lessonId={lid}", wait_until="networkidle")
            page.wait_for_selector(expected_sel, timeout=10000)
            page.wait_for_timeout(900)  # 等待 smooth scroll 完成
            st = dom_state(page)
            view = visible_in_viewport(page, expected_sel)
            scroll_calls = page.evaluate("() => window.__scrollCalls")
            row_text = page.locator(expected_sel).inner_text().replace("\n", " ")
            s = shot(page, shotname)
            # 实际滚动容器为 .el-tabs__content（el-tabs lazy 子面板），非 .wb-page
            scrolled = st["tabContentScrollTop"] > 0 or st["scrollTop"] > 0
            retried = any(c.get("rowRect", {}).get("h", 0) > 0 for c in scroll_calls[1:])
            ok = (st["activeTab"] == expect_tab and st["guidedRows"] == 1
                  and st["guidedTableRows"] == 1
                  and st["dialogs"] == 0
                  and mock.count("/api/workbench/overview") == 1
                  and st["url"] == "/workbench"
                  and view["inViewport"] and scrolled
                  and len(scroll_calls) >= 2 and retried and not errors)
            record(f"4.助手引导-{label}", ok,
                   {"active": st["activeTab"], "guidedRows": st["guidedRows"],
                    "guidedRowText": row_text, "viewport": view,
                    "scrollTop": st["scrollTop"], "tabContentScrollTop": st["tabContentScrollTop"],
                    "scrollContainerScrolled": scrolled, "scrollCallCount": len(scroll_calls),
                    "rAFRetryWithSizedRow": retried, "scrollCalls": scroll_calls,
                    "overviewCalls": mock.count("/api/workbench/overview"),
                    "monthCalls": mock.count("/api/workbench/month-lessons"),
                    "missedCalls": mock.count("/api/workbench/missed-lessons"),
                    "dialogs": st["dialogs"], "url": st["url"], "errors": errors}, s)
            ctx.close()

        # ---------- 5. 五态 ----------
        # loading（延迟响应）
        mock.reset()
        mock.delay["/api/workbench/overview"] = 1.5
        ctx, page, errors = start_page(browser, mock)
        page.goto(BASE + "workbench", wait_until="domcontentloaded")
        page.wait_for_selector(".wb-metric-card .el-statistic", timeout=10000)
        st_loading = dom_state(page)
        s_loading = shot(page, "07-state-loading-1440")
        record("5a.loading态不塌陷",
               st_loading["loadingMasks"] >= 1 and st_loading["elCard"] == 1
               and st_loading["elStatistic"] == 2 and st_loading["todayPanel"] == 1
               and st_loading["todoPanel"] == 1 and not errors,
               {"loadingMasks": st_loading["loadingMasks"], "elCard": st_loading["elCard"],
                "elStatistic": st_loading["elStatistic"], "todayPanel": st_loading["todayPanel"],
                "todoPanel": st_loading["todoPanel"], "errors": errors}, s_loading)
        ctx.close()

        # empty
        mock.reset()
        mock.data["overview"]["todayLessons"] = []
        mock.data["overview"]["todos"] = []
        mock.data["overview"]["stats"] = {"todayLessonCount": 0, "monthPendingCount": 0, "todoCount": 0, "missedCount": 0}
        mock.data["month"] = {"month": MONTH, "subjectId": None, "total": 0, "lessons": []}
        mock.data["missed"] = {"month": PREV_MONTH, "total": 0, "lessons": []}
        ctx, page, errors = start_page(browser, mock)
        page.goto(BASE + "workbench", wait_until="networkidle")
        page.wait_for_selector(".wb-metric-card .el-statistic")
        empty_today = dom_state(page)
        empty_today_text = page.locator(".timeline-card").inner_text() + " | " + page.locator(".todo-card").inner_text()
        s_empty = shot(page, "08-state-empty-today-1440")
        page.get_by_role("tab", name=re.compile("本月排课")).click()
        page.wait_for_selector(".subject-bar")
        empty_month_text = page.locator(".wb-tab-body").inner_text()
        page.get_by_role("tab", name=re.compile("上月漏点")).click()
        page.wait_for_selector(".missed-tip")
        empty_missed_text = page.locator(".wb-tab-body").inner_text()
        s_empty_m = shot(page, "09-state-empty-missed-1440")
        record("5b.empty态三视图空态文案",
               empty_today["tabLabels"] == ["今日 0", "本月排课 —", "上月漏点 0"]
               and "今天没有课" in empty_today_text and "暂无待处理的未挂账退款" in empty_today_text
               and "本月暂无排课" in empty_month_text and "上月没有漏点的课次" in empty_missed_text
               and not errors,
               {"tabs": empty_today["tabLabels"], "statValues": empty_today["statTexts"],
                "todayEmpty": "今天没有课" in empty_today_text,
                "todoEmpty": "暂无待处理的未挂账退款" in empty_today_text,
                "monthEmpty": "本月暂无排课" in empty_month_text,
                "missedEmpty": "上月没有漏点的课次" in empty_missed_text, "errors": errors}, s_empty)

        # error（code 非 0 + 重试）
        mock.reset()
        mock.error["/api/workbench/overview"] = (50001, "服务暂时不可用")
        mock.error["/api/workbench/month-lessons"] = (50002, "排课列表加载失败")
        mock.error["/api/workbench/missed-lessons"] = (50003, "漏点列表加载失败")
        ctx, page, errors = start_page(browser, mock)
        page.goto(BASE + "workbench", wait_until="networkidle")
        page.wait_for_selector(".wb-view-error")
        err_today = dom_state(page)
        s_err = shot(page, "10-state-error-today-1440")
        page.get_by_role("tab", name=re.compile("本月排课")).click()
        page.wait_for_selector(".wb-view-error")
        err_month = dom_state(page)
        page.get_by_role("tab", name=re.compile("上月漏点")).click()
        page.wait_for_selector(".wb-view-error")
        err_missed = dom_state(page)
        # 恢复服务并点击重试
        del mock.error["/api/workbench/missed-lessons"]
        page.locator(".wb-view-error button", has_text="重试").click()
        page.wait_for_selector(".missed-tip ~ .el-table .el-table__row")
        recovered = dom_state(page)
        record("5c.error态非0/重试入口可用/错误不显示为0",
               len(err_today["viewErrors"]) == 1 and "加载失败" in err_today["viewErrors"][0]
               and err_today["elStatistic"] == 0 and "今日进度与待办暂不可用" in err_today["viewErrors"][0]
               and len(err_month["viewErrors"]) == 1 and "本月排课加载失败" in err_month["viewErrors"][0]
               and len(err_missed["viewErrors"]) == 1 and "上月漏点加载失败" in err_missed["viewErrors"][0]
               and recovered["missedTip"] == 1 and recovered["viewErrors"] == []
               and recovered["activeTab"] == "上月漏点 24",
               {"todayError": err_today["viewErrors"], "todayStatistic": err_today["elStatistic"],
                "monthError": err_month["viewErrors"], "missedError": err_missed["viewErrors"],
                "afterRetry": {"active": recovered["activeTab"], "errors": recovered["viewErrors"],
                               "missedCalls": mock.count("/api/workbench/missed-lessons")}}, s_err)
        ctx.close()

        # edge（长学生名 / 多条 operable / 月度为 0）
        mock.reset()
        long_name = "欧阳司徒慕容长名字测试同学甲乙丙丁戊己庚辛"
        mock.data["overview"]["todayLessons"] = [
            lesson(101 + i, TODAY, long_name if i == 0 else f"可办学生{i}", "PENDING", True,
                   start=f"{8+i:02d}:00", end=f"{9+i:02d}:00") for i in range(6)
        ]
        mock.data["overview"]["stats"]["todayLessonCount"] = 6
        mock.data["overview"]["todos"] = [todo(400 + i, long_name, 999999) for i in range(1, 5)]
        mock.data["month"] = {"month": MONTH, "subjectId": None, "total": 0, "lessons": []}
        ctx, page, errors = start_page(browser, mock, viewport={"width": 390, "height": 844})
        page.goto(BASE + "workbench", wait_until="networkidle")
        page.wait_for_selector(".wb-metric-card .el-statistic")
        st_edge = dom_state(page)
        edge_today_text = page.locator(".timeline-card").inner_text()
        s_edge = shot(page, "11-state-edge-390")
        page.get_by_role("tab", name=re.compile("本月排课")).click()
        page.wait_for_selector(".subject-bar")
        st_edge_month = dom_state(page)
        record("5d.edge态长名/多条operable/月度0",
               st_edge["todayRows"] == 6 and st_edge["tabLabels"][0] == "今日 6"
               and st_edge["tabLabels"][1] == "本月排课 —"
               and long_name in edge_today_text
               and st_edge_month["tabLabels"][1] == "本月排课 0"
               and "本月暂无排课" in page.locator(".wb-tab-body").inner_text()
               and st_edge["docScrollWidth"] <= st_edge["innerWidth"]
               and st_edge_month["docScrollWidth"] <= st_edge_month["innerWidth"]
               and not errors,
               {"todayRows": st_edge["todayRows"], "tabsToday": st_edge["tabLabels"],
                "tabsMonth": st_edge_month["tabLabels"],
                "docScrollWidth": st_edge["docScrollWidth"], "innerWidth": st_edge["innerWidth"],
                "errors": errors}, s_edge)
        ctx.close()

        # ---------- 6. 两档分辨率 ----------
        for w, h, tag in [(1440, 900, "1440"), (390, 844, "390")]:
            mock.reset()
            ctx, page, errors = start_page(browser, mock, viewport={"width": w, "height": h})
            page.goto(BASE + "workbench", wait_until="networkidle")
            page.wait_for_selector(".wb-metric-card .el-statistic")
            t = dom_state(page)
            s_today = shot(page, f"12-responsive-{tag}-today")
            for tab, sel, stname in [("本月排课", ".subject-bar", f"13-responsive-{tag}-month"),
                                     ("上月漏点", ".missed-tip", f"14-responsive-{tag}-missed")]:
                page.get_by_role("tab", name=re.compile(tab)).click()
                page.wait_for_selector(sel)
                cur = dom_state(page)
                ok = (cur["docScrollWidth"] <= cur["innerWidth"]
                      and cur["pageScrollWidth"] <= cur["pageClientWidth"] + 1
                      and not errors)
                record(f"6.{tag}×{h}-{tab}无横向溢出/无报错", ok,
                       {"docScrollWidth": cur["docScrollWidth"], "innerWidth": cur["innerWidth"],
                        "pageScrollWidth": cur["pageScrollWidth"], "pageClientWidth": cur["pageClientWidth"],
                        "errors": errors}, shot(page, stname))
            ok_today = (t["docScrollWidth"] <= t["innerWidth"]
                        and t["pageScrollWidth"] <= t["pageClientWidth"] + 1 and not errors)
            record(f"6.{tag}×{h}-今日无横向溢出/无报错", ok_today,
                   {"docScrollWidth": t["docScrollWidth"], "innerWidth": t["innerWidth"],
                    "pageScrollWidth": t["pageScrollWidth"], "pageClientWidth": t["pageClientWidth"],
                    "headerScrollWidth": t["headerScrollWidth"], "headerClientWidth": t["headerClientWidth"],
                    "errors": errors}, s_today)
            if tag == "390":
                record("6b.390顶栏内容未被裁切", t["headerScrollWidth"] <= t["headerClientWidth"],
                       {"headerScrollWidth": t["headerScrollWidth"],
                        "headerClientWidth": t["headerClientWidth"],
                        "note": ".wb-shell overflow:hidden 裁掉顶栏右侧 45px，属应用壳响应式问题"},
                       s_today)
            ctx.close()

        # ---------- 7. 视觉验收（源码 + 运行时 DOM） ----------
        wb_src = {}
        for root, _, files in os.walk(os.path.join(SRC, "views", "workbench")):
            for fn in files:
                if fn.endswith((".vue", ".ts")):
                    fp = os.path.join(root, fn)
                    with open(fp, "r", encoding="utf-8", errors="replace") as f:
                        wb_src[fn] = f.read()
        joined = "\n".join(wb_src.values())
        # 去掉注释与 var(--el-*) 后查裸色值
        no_var = re.sub(r"var\(--[a-zA-Z0-9-]+\)", "", joined)
        raw_hex = re.findall(r"#[0-9a-fA-F]{3,8}\b", no_var)
        raw_px_font = re.findall(r"font-size:\s*\d+px", joined)
        items = {
            "无渐变": "gradient(" not in joined.lower(),
            "无eyebrow/装饰小标题": "eyebrow" not in joined.lower(),
            "无手写SVG": "<svg" not in joined.lower() and "<path" not in joined.lower(),
            "无裸色值": len(raw_hex) == 0,
            "无手写tab": "el-tabs" in wb_src.get("WorkbenchView.vue", "") and "role=\"tab\"" not in joined,
            "无柱状图": "bar-row" not in joined and "bar-fill" not in joined,
            "指标卡el-card+el-statistic+el-progress": all(
                k in wb_src.get("WorkbenchView.vue", "") for k in ["el-card", "el-statistic", "el-progress"]),
            "图标来自@element-plus/icons-vue": "@element-plus/icons-vue" in joined
                and "Calendar" in wb_src.get("WorkbenchView.vue", "")
                and "Tickets" in wb_src.get("WorkbenchView.vue", "")
                and "ArrowRight" in wb_src.get("TodoPanel.vue", ""),
            "无:deep()": ":deep(" not in joined,
            "无覆盖el-*外观的颜色/字号/圆角": not re.search(
                r"\.el-[a-z-]+[^{]*\{[^}]*(?:color|font-size|border-radius)\s*:", joined),
            "五态源码分支齐全": all(k in joined for k in ["overviewLoading", "overviewError", "monthError",
                                                   "missedError", "empty-text", "empty-line", "agent-guided-lesson"]),
        }
        # 运行时 DOM 核对
        mock.reset()
        ctx, page, errors = start_page(browser, mock)
        page.goto(BASE + "workbench", wait_until="networkidle")
        page.wait_for_selector(".wb-metric-card .el-statistic")
        rt = dom_state(page)
        rt_checks = {
            "el-tabs语义(3项)": page.locator(".wb-view-tabs.el-tabs .el-tabs__item").count() == 3,
            "el-card指标卡": rt["elCard"] == 1,
            "el-statistic": rt["elStatistic"] == 2,
            "el-progress": rt["elProgress"] == 1,
            "Element图标svg": page.locator(".wb-metric-actions .el-icon svg").count() == 2,
            "无业务手写svg": page.locator(".wb-page svg").count() == page.locator(".wb-page .el-icon svg").count(),
            "主操作唯一": len(rt["nonLinkPrimary"]) == 1,
            "无console/pageerror": len(errors) == 0,
        }
        record("7.视觉验收源码+DOM逐项核对", all(items.values()) and all(rt_checks.values()),
               {"source": items, "runtime": rt_checks,
                "rawHex": raw_hex, "rawPxFont": raw_px_font,
                "svgInPage": page.locator(".wb-page svg").count(),
                "elIconSvg": page.locator(".wb-page .el-icon svg").count()},
               os.path.join(OUT, "01-today-populated-1440.png"))
        ctx.close()
        browser.close()

    with open(os.path.join(OUT, "report.json"), "w", encoding="utf-8") as f:
        json.dump(report, f, ensure_ascii=False, indent=2)
    print("\nTOTAL:", sum(1 for c in report["checks"] if c["pass"]), "/", len(report["checks"]))


if __name__ == "__main__":
    main()
