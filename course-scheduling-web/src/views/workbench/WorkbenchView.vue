<script setup lang="ts">
import { ArrowRight } from "@element-plus/icons-vue";
import { useSubjectsStore } from "@/stores/subjects";
import { formatYuan } from "@/utils/money";
import OpConfirmDialog from "@/components/OpConfirmDialog.vue";
import RoleAvatar from "@/components/RoleAvatar.vue";
import CompleteLessonDialog from "@/components/lesson/CompleteLessonDialog.vue";
import BatchLessonDialog from "@/components/lesson/BatchLessonDialog.vue";
import LeaveLessonDialog from "@/components/lesson/LeaveLessonDialog.vue";
import PartialLessonDialog from "@/components/lesson/PartialLessonDialog.vue";
import BillDetailDialog from "@/components/billing/BillDetailDialog.vue";
import MonthSwitcher from "@/components/MonthSwitcher.vue";
import AttentionPanel from "./components/AttentionPanel.vue";
import AttendancePanel from "./components/AttendancePanel.vue";
import CockpitDashboard from "./cockpit/CockpitDashboard.vue";
import MissedLessonsPanel from "./components/MissedLessonsPanel.vue";
import MonthLessonsPanel from "./components/MonthLessonsPanel.vue";
import TodayLessonsPanel from "./components/TodayLessonsPanel.vue";
import StudentsDirectory from "./components/StudentsDirectory.vue";
import {
  useWorkbenchView,
  registerWorkbenchPageContext,
} from "./hooks/useWorkbenchView";
import { useWorkbenchModel } from "./hooks/useWorkbenchModel";
import { useWorkbenchActions } from "./hooks/useWorkbenchActions";
import { useWorkbenchGuide } from "./hooks/useWorkbenchGuide";

/**
 * 教师工作台：今日课程、月度概况、月度明细、学生与课程。
 * 月度口径：已上/已排按 lesson_date，实收按 paid_date；办理动作仍以服务端 operable 为准。
 */
const subjectsStore = useSubjectsStore();
const view = useWorkbenchView();
const {
  activeView,
  detailTab,
  setView,
  guidedLessonId,
  agentContext,
  CONTEXT_OWNER,
} = view;

const model = useWorkbenchModel(view);
const {
  overview,
  overviewLoading,
  overviewError,
  selectedMonth,
  summary,
  summaryLoading,
  summaryError,
  monthData,
  monthLoading,
  monthError,
  billData,
  billLoading,
  billError,
  missedData,
  missedLoading,
  missedError,
  attentionPendingLoading,
  monthSubjectId,
  monthPage,
  billPage,
  missedPage,
  monthSize,
  billSize,
  missedSize,
  missedDrawer,
  todayPanelRef,
  completeState,
  partialState,
  leaveState,
  batchState,
  transferState,
  billDetailState,
  missedCount,
  legacyPendingCount,
  deferredPendingCount,
  pausedStudentCount,
  todayLessons,
  todayOperableCount,
  attentionPendingCount,
  attentionPendingLessons,
  showAttentionAside,
  isSelectedToday,
  dayLabel,
  todayHeading,
  todayMonthPendingHint,
  transferHint,
  monthLabelText,
  summaryMonthText,
  trendRows,
  trendPeriod,
  currentRealMonth,
  monthCountBadge,
  billCountBadge,
  billRows,
  summaryBarWidth,
  studentNameText,
  taughtMax,
  amountMax,
  shiftDate,
  resetToToday,
  loadOverview,
  loadSummary,
  loadMonthLessons,
  loadMonthBills,
  loadMissedLessons,
  setSelectedMonth,
  onSubjectChange,
  onMonthSizeChange,
  onBillSizeChange,
  onMissedSizeChange,
  openMissed,
} = model;

const {
  openComplete,
  openPartial,
  openLeave,
  onBatchChanged,
  onBatchComplete,
  onBatchLeave,
  openTransfer,
  openLegacyPending,
  openDeferredPending,
  openPausedStudents,
  openBillDetail,
  goMonthCourse,
  onActionChanged,
  onTransferConfirm,
} = useWorkbenchActions({ model, setView });

registerWorkbenchPageContext({
  agentContext,
  CONTEXT_OWNER,
  overview: model.overview,
  guidedLessonId,
  completeState,
  partialState,
  leaveState,
});

useWorkbenchGuide({
  route: view.route,
  router: view.router,
  setView,
  guidedLessonId,
  model,
});
</script>

<template>
  <div
    class="wbv-page"
    :class="{
      'is-detail': activeView === 'detail',
      'is-attendance': activeView === 'detail' && detailTab === 'attendance',
    }"
  >
    <!-- 驾驶舱（默认首屏） -->
    <CockpitDashboard v-if="activeView === 'cockpit'" />
    <!-- 今日课程 -->
    <template v-else-if="activeView === 'today'">
      <header class="wbv-head">
        <div>
          <h1>{{ todayHeading }}</h1>
          <p class="wbv-sub">
            {{ todayMonthPendingHint
            }}<template v-if="todayOperableCount > 0">
              · <strong>{{ todayOperableCount }} 节待记录</strong>
            </template>
          </p>
        </div>
        <div class="wbv-date-nav" aria-label="切换日期">
          <button type="button" class="wbv-month-nav" aria-label="前一天" @click="shiftDate(-1)">
            <el-icon><ArrowLeft /></el-icon>
          </button>
          <button
            type="button"
            class="wbv-date-today"
            :class="{ active: isSelectedToday }"
            :disabled="isSelectedToday"
            @click="resetToToday"
          >
            今天
          </button>
          <button type="button" class="wbv-month-nav" aria-label="后一天" @click="shiftDate(1)">
            <el-icon><ArrowRight /></el-icon>
          </button>
        </div>
      </header>

      <div v-if="overviewError && !overview" class="wbv-error">
        <span>工作台数据加载失败，今日课表暂不可用</span>
        <el-button link type="primary" :loading="overviewLoading" @click="loadOverview">重试</el-button>
      </div>

      <template v-else>
        <div v-if="overviewError" class="wbv-error">
          <span>今日数据刷新失败，可能不是最新结果</span>
          <el-button link type="primary" :loading="overviewLoading" @click="loadOverview">重试</el-button>
        </div>
        <div class="wbv-today-grid" :class="{ 'has-aside': showAttentionAside }">
          <div ref="todayPanelRef" class="wbv-today-main">
            <TodayLessonsPanel
              :lessons="todayLessons"
              :date="overview?.date ?? ''"
              :loading="overviewLoading"
              :guided-lesson-id="guidedLessonId"
              :day-label="dayLabel"
              @complete="openComplete"
              @partial="openPartial"
              @leave="openLeave"
              @batch-complete="onBatchComplete"
              @batch-leave="onBatchLeave"
            />
          </div>
          <aside v-if="showAttentionAside" class="wbv-today-aside">
            <AttentionPanel
              :pending-lessons="attentionPendingLessons"
              :pending-count="attentionPendingCount"
              :missed-lessons="missedData?.lessons ?? []"
              :missed-count="missedCount"
              :missed-month="missedData?.month"
              :todos="overview?.todos ?? []"
              :legacy-pending-count="legacyPendingCount"
              :deferred-pending-count="deferredPendingCount"
              :paused-student-count="pausedStudentCount"
              :loading="overviewLoading || attentionPendingLoading"
              @open-month="goMonthCourse"
              @open-missed="openMissed"
              @open-legacy="openLegacyPending"
              @open-deferred="openDeferredPending"
              @open-paused="openPausedStudents"
              @transfer="openTransfer"
            />
          </aside>
        </div>
      </template>
    </template>

    <!-- 月度概况 -->
    <template v-else-if="activeView === 'overview'">
      <header class="wbv-head">
        <div>
          <div class="wbv-month-heading">
            <MonthSwitcher v-model="selectedMonth" />
          </div>
          <p class="wbv-sub">已上节数按课程日期归属，实收按实际收款日期归属</p>
        </div>
        <button type="button" class="wbv-text-cta" @click="goMonthCourse">
          查看本月明细 <el-icon :size="13"><ArrowRight /></el-icon>
        </button>
      </header>

      <div v-if="summaryError" class="wbv-error">
        <span>月度概况加载失败，请稍后重试</span>
        <el-button link type="primary" :loading="summaryLoading" @click="loadSummary">重试</el-button>
      </div>

      <div v-loading="summaryLoading" class="wbv-overview-body">
        <section class="wbv-card wbv-summary-band" aria-label="月度核心数字">
          <div class="wbv-sum-cell">
            <span class="wbv-sum-label">已上节数</span>
            <div class="wbv-sum-value">
              {{ summary?.taughtCount ?? "—" }}<span>节</span>
            </div>
            <p class="wbv-sum-meta">
              <strong>已排 {{ summary?.scheduledCount ?? "—" }} 节</strong> · 其中部分上课
              {{ summary?.partialCount ?? "—" }} 节
            </p>
          </div>
          <div class="wbv-sum-cell">
            <span class="wbv-sum-label">实收</span>
            <div class="wbv-sum-value wbv-sum-money">
              {{ summary ? formatYuan(summary.receivedAmount) : "—" }}
            </div>
            <p class="wbv-sum-meta">
              <strong>{{ summary?.receivedCount ?? "—" }} 笔已收</strong> · 收款日期在
              {{ summaryMonthText }}
            </p>
          </div>
        </section>

        <section class="wbv-card wbv-history-card">
          <header class="wbv-history-head">
            <div>
              <h2>近 6 个月</h2>
              <p>每月已上节数与实收</p>
            </div>
            <span class="wbv-trend-period">{{ trendPeriod }}</span>
          </header>
          <table class="wbv-history-table">
            <colgroup>
              <col style="width: 21%" />
              <col style="width: 39%" />
              <col style="width: 40%" />
            </colgroup>
            <thead>
              <tr>
                <th>月份</th>
                <th>已上节数</th>
                <th>实收</th>
              </tr>
            </thead>
            <tbody>
              <tr v-if="!trendRows.length">
                <td colspan="3" class="wbv-table-empty">
                  {{ summaryLoading ? "正在加载…" : "这个月还没有可对比的数据" }}
                </td>
              </tr>
              <tr
                v-for="row in trendRows"
                :key="row.month"
                :class="{ selected: row.month === selectedMonth }"
              >
                <td class="wbv-history-month">
                  <strong>{{ row.month }}</strong>
                  <span v-if="row.month === currentRealMonth">本月</span>
                  <span v-else-if="row.month === selectedMonth">所选</span>
                </td>
                <td>
                  <div class="wbv-bar-cell">
                    <span class="num">{{ row.taughtCount }} 节</span>
                    <span class="wbv-inline-bar">
                      <i :style="{ width: summaryBarWidth(row.taughtCount, taughtMax()) }" />
                    </span>
                  </div>
                </td>
                <td>
                  <div class="wbv-bar-cell">
                    <span class="num">{{ formatYuan(row.receivedAmount) }}</span>
                    <span class="wbv-inline-bar is-money">
                      <i :style="{ width: summaryBarWidth(row.receivedAmount, amountMax()) }" />
                    </span>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </section>
      </div>
    </template>

    <!-- 月度明细 -->
    <template v-else-if="activeView === 'detail'">
      <header class="wbv-head">
        <div>
          <div class="wbv-month-heading">
            <MonthSwitcher v-model="selectedMonth" />
          </div>
        </div>
        <button type="button" class="wbv-text-cta" @click="setView('overview')">
          回到月度概况 <el-icon :size="13"><ArrowRight /></el-icon>
        </button>
      </header>

      <section class="wbv-card wbv-detail-card">
        <div class="wbv-detail-top">
          <div class="wbv-subtabs" role="tablist" aria-label="月度明细类型">
            <button
              type="button"
              role="tab"
              class="wbv-subtab"
              :class="{ active: detailTab === 'course' }"
              :aria-selected="detailTab === 'course'"
              @click="setView('detail-course')"
            >
              课程明细 <span class="wbv-subcount">{{ monthCountBadge }}</span>
            </button>
            <button
              type="button"
              role="tab"
              class="wbv-subtab"
              :class="{ active: detailTab === 'bill' }"
              :aria-selected="detailTab === 'bill'"
              @click="setView('detail-bill')"
            >
              收费明细 <span class="wbv-subcount">{{ billCountBadge }}</span>
            </button>
            <button
              type="button"
              role="tab"
              class="wbv-subtab"
              :class="{ active: detailTab === 'attendance' }"
              :aria-selected="detailTab === 'attendance'"
              @click="setView('detail-attendance')"
            >
              上课情况
            </button>
          </div>
          <span class="wbv-detail-note">
            {{
              detailTab === "bill"
                ? "金额单位为人民币"
                : detailTab === "attendance"
                  ? "查看这个月的上课与请假记录"
                  : "已上 = 已完成 + 部分上课"
            }}
          </span>
        </div>

        <!-- 课程明细 -->
        <div v-if="detailTab === 'course'" class="wbv-detail-panel">
          <div class="wbv-toolbar">
            <div class="wbv-toolbar-left">
              <el-select
                :model-value="monthSubjectId"
                class="wbv-select"
                aria-label="按学科筛选"
                @update:model-value="onSubjectChange"
              >
                <el-option label="全部学科" :value="0" />
                <el-option
                  v-for="subject in subjectsStore.enabled"
                  :key="subject.id"
                  :label="subject.name"
                  :value="subject.id"
                />
              </el-select>
              <span class="wbv-filter-note">共 {{ monthData?.total ?? "—" }} 节</span>
            </div>
            <span class="wbv-filter-note">每节计 1 条 · 按日期倒序</span>
          </div>

          <div v-if="monthError" class="wbv-error wbv-error-inset">
            <span>课程明细加载失败，请稍后重试</span>
            <el-button link type="primary" :loading="monthLoading" @click="loadMonthLessons(monthPage)">
              重试
            </el-button>
          </div>
          <template v-else>
            <MonthLessonsPanel
              :data="monthData"
              :loading="monthLoading"
              :guided-lesson-id="guidedLessonId"
              @complete="openComplete"
              @partial="openPartial"
              @leave="openLeave"
            />
            <div class="wbv-pager">
              <el-pagination
                v-model:current-page="monthPage"
                v-model:page-size="monthSize"
                :total="monthData?.total ?? 0"
                :page-sizes="[10, 20, 50]"
                :disabled="monthLoading"
                background
                layout="total, sizes, prev, pager, next"
                @current-change="loadMonthLessons"
                @size-change="onMonthSizeChange"
              />
            </div>
          </template>
        </div>

        <!-- 收费明细 -->
        <div v-else-if="detailTab === 'bill'" class="wbv-detail-panel">
          <div class="wbv-toolbar">
            <span class="wbv-filter-note">
              收款日期在 {{ monthLabelText }} 的已收收费单
            </span>
            <span class="wbv-filter-note">共 {{ billData?.total ?? "—" }} 笔</span>
          </div>

          <div v-if="billError" class="wbv-error wbv-error-inset">
            <span>收费明细加载失败，请稍后重试</span>
            <el-button link type="primary" :loading="billLoading" @click="loadMonthBills(billPage)">
              重试
            </el-button>
          </div>
          <template v-else>
            <div v-loading="billLoading" class="wbv-bill-wrap">
              <table v-if="billRows.length" class="wbv-bill-table">
                <colgroup>
                  <col style="width: 20%" />
                  <col style="width: 17%" />
                  <col style="width: 21%" />
                  <col style="width: 17%" />
                  <col style="width: 10%" />
                  <col style="width: 15%" />
                </colgroup>
                <thead>
                  <tr>
                    <th>学生</th>
                    <th>账单月份</th>
                    <th>收款日期</th>
                    <th>金额</th>
                    <th>状态</th>
                    <th class="align-right">操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="bill in billRows" :key="bill.id">
                    <td>
                      <div class="wbv-bill-student">
                        <RoleAvatar role="STUDENT" :size="24" :name="bill.studentName" />
                        <strong>{{ studentNameText(bill.studentName) }}</strong>
                      </div>
                    </td>
                    <td class="num">{{ bill.month }}</td>
                    <td class="num">{{ bill.paidDate ?? "—" }}</td>
                    <td class="num wbv-bill-amount">{{ formatYuan(bill.totalAmount) }}</td>
                    <td><span class="wbv-paid"><i />{{ bill.statusLabel }}</span></td>
                    <td class="align-right">
                      <button type="button" class="wbv-row-link" @click="openBillDetail(bill.id)">
                        查看收费单
                      </button>
                    </td>
                  </tr>
                </tbody>
              </table>
              <div v-else-if="!billLoading" class="wbv-table-empty wbv-bill-empty">
                这个月还没有已收收费单
              </div>
            </div>

            <div class="wbv-pager">
              <span v-if="billData">合计 {{ formatYuan(billData.totalAmount) }}</span>
              <el-pagination
                v-model:current-page="billPage"
                v-model:page-size="billSize"
                :total="billData?.total ?? 0"
                :page-sizes="[10, 20, 50]"
                :disabled="billLoading"
                background
                layout="total, sizes, prev, pager, next"
                @current-change="loadMonthBills"
                @size-change="onBillSizeChange"
              />
            </div>
          </template>
        </div>

        <!-- 上课情况：保留原工作台能力，作为月度明细的第三类记录 -->
        <div v-else class="wbv-attendance-wrap">
          <!-- 等概况带回服务端月份后再挂载，避免直达该视图时先发一次无月份的请求。 -->
          <AttendancePanel
            v-if="selectedMonth"
            :month="selectedMonth"
            @update:month="setSelectedMonth"
          />
        </div>
      </section>
    </template>

    <!-- 学生与课程 -->
    <StudentsDirectory v-else />

    <!-- 上月漏点：保留为今日待处理的补充抽屉 -->
    <el-drawer
      v-model="missedDrawer"
      title="上月漏点补记"
      size="600px"
      :append-to-body="false"
      class="wbv-missed-drawer"
    >
      <div class="wbv-missed-content">
        <p class="wbv-missed-note">
          上月漏点仍可按完成、部分上课或请假补记；补齐后会自动从列表移除，并重新进入月度统计。
        </p>
        <div v-if="missedError" class="wbv-error">
          <span>上月漏点加载失败，请稍后重试</span>
          <el-button link type="primary" :loading="missedLoading" @click="loadMissedLessons(missedPage)">
            重试
          </el-button>
        </div>
        <template v-else>
          <MissedLessonsPanel
            :data="missedData"
            :loading="missedLoading"
            :guided-lesson-id="guidedLessonId"
            @complete="openComplete"
            @partial="openPartial"
            @leave="openLeave"
          />
          <div class="wbv-pager wbv-drawer-pager">
            <el-pagination
              v-model:current-page="missedPage"
              v-model:page-size="missedSize"
              :total="missedData?.total ?? 0"
              :page-sizes="[10, 20, 50]"
              :disabled="missedLoading"
              background
              layout="total, sizes, prev, pager, next"
              @current-change="loadMissedLessons"
              @size-change="onMissedSizeChange"
            />
          </div>
        </template>
      </div>
    </el-drawer>

    <CompleteLessonDialog
      v-model="completeState.visible"
      :lesson="completeState.target"
      @success="onActionChanged"
      @invalidated="onActionChanged"
    />
    <PartialLessonDialog
      v-model="partialState.visible"
      :lesson="partialState.target"
      @success="onActionChanged"
      @invalidated="onActionChanged"
    />
    <LeaveLessonDialog
      v-model="leaveState.visible"
      :lesson="leaveState.target"
      @success="onActionChanged"
      @invalidated="onActionChanged"
    />
    <BatchLessonDialog
      v-model="batchState.visible"
      :action="batchState.action"
      :lesson-ids="batchState.lessonIds"
      @success="onBatchChanged"
      @invalidated="onBatchChanged"
    />
    <OpConfirmDialog
      v-model="transferState.visible"
      title="未挂账退款 · 已转账"
      ok-text="确认已转账"
      :hint="transferHint"
      :loading="transferState.loading"
      @confirm="onTransferConfirm"
    />
    <BillDetailDialog v-model="billDetailState.visible" :bill-id="billDetailState.billId" />
  </div>
</template>

<style scoped>
.wbv-page {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 12px;
}
.wbv-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 24px;
  min-width: 0;
}
.wbv-head h1 {
  margin: 0;
  color: var(--wbv-text);
  font-size: var(--wbv-font-2xl);
  font-weight: 650;
  letter-spacing: -0.01em;
  line-height: 1.3;
}
.wbv-sub {
  margin: 2px 0 0;
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-sm);
  line-height: 1.5;
}
.wbv-sub strong {
  color: var(--el-color-warning);
  font-weight: 600;
}
.wbv-month-heading {
  display: flex;
  align-items: center;
  gap: 3px;
}
.wbv-month-heading h1 {
  margin: 0 7px;
}
.wbv-date-nav {
  display: flex;
  align-items: center;
  gap: 3px;
  padding-bottom: 3px;
}
.wbv-date-today {
  height: 24px;
  padding: 0 8px;
  border: 1px solid var(--wbv-line);
  border-radius: 4px;
  background: var(--wbv-panel);
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-sm);
  cursor: pointer;
}
.wbv-date-today.active {
  color: var(--wbv-text-3);
  cursor: default;
}
.wbv-date-today:not(:disabled):hover {
  border-color: var(--wbv-accent);
  color: var(--wbv-accent);
}
.wbv-month-nav {
  display: inline-grid;
  width: 24px;
  height: 24px;
  padding: 0;
  flex: 0 0 auto;
  place-items: center;
  border: 0;
  border-radius: 4px;
  background: transparent;
  color: var(--wbv-text-3);
  cursor: pointer;
  transition: background 0.15s, color 0.15s;
}
.wbv-month-nav:hover {
  background: var(--wbv-hover);
  color: var(--wbv-text);
}
.wbv-month-nav:focus-visible,
.wbv-text-cta:focus-visible,
.wbv-row-link:focus-visible,
.wbv-subtab:focus-visible {
  outline: 2px solid var(--el-color-primary-light-5);
  outline-offset: 2px;
}
.wbv-text-cta {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 0;
  border: 0;
  background: transparent;
  color: var(--wbv-accent);
  font-size: var(--wbv-font-sm);
  white-space: nowrap;
  cursor: pointer;
}
.wbv-text-cta:hover {
  color: var(--wbv-accent-hover);
}
.wbv-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 10px 14px;
  border: 1px solid var(--el-color-danger-light-7);
  border-radius: 6px;
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
  font-size: var(--wbv-font-sm);
}
.wbv-error-inset {
  margin: 0 12px 10px;
}
.wbv-today-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  align-items: start;
  gap: 12px;
  min-width: 0;
}
.wbv-today-grid.has-aside {
  grid-template-columns: minmax(0, 1fr) 280px;
}
.wbv-today-main,
.wbv-today-aside {
  min-width: 0;
}
.wbv-today-aside {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

/* 月度卡片 */
.wbv-card {
  min-width: 0;
  border: 1px solid var(--wbv-line);
  border-radius: 8px;
  background: var(--wbv-panel);
  overflow: hidden;
}
.wbv-overview-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.wbv-summary-band {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  padding: 12px 16px;
}
.wbv-sum-cell {
  min-width: 0;
  padding-right: 16px;
}
.wbv-sum-cell + .wbv-sum-cell {
  padding-right: 0;
  padding-left: 16px;
  border-left: 1px solid var(--wbv-line-soft);
}
.wbv-sum-label {
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-sm);
}
.wbv-sum-value {
  margin-top: 4px;
  color: var(--wbv-text);
  font-size: var(--wbv-font-4xl);
  font-weight: 650;
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.02em;
  line-height: 1.15;
}
.wbv-sum-value span {
  margin-left: 5px;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-sm);
  font-weight: 500;
  letter-spacing: 0;
}
.wbv-sum-value.wbv-sum-money {
  font-size: var(--wbv-font-3xl);
}
.wbv-sum-meta {
  margin: 4px 0 0;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  line-height: 1.5;
}
.wbv-sum-meta strong {
  color: var(--wbv-text-2);
  font-weight: 600;
}
.wbv-history-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 14px 10px;
}
.wbv-history-head h2 {
  margin: 0 0 4px;
  color: var(--wbv-text);
  font-size: var(--wbv-font-lg);
  font-weight: 650;
}
.wbv-history-head p {
  margin: 0;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
}
.wbv-trend-period {
  padding-top: 2px;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  white-space: nowrap;
}
.wbv-history-table {
  width: 100%;
  border-collapse: collapse;
  table-layout: fixed;
}
.wbv-history-table th,
.wbv-history-table td {
  padding: 0 14px;
  text-align: left;
}
.wbv-history-table th {
  height: 36px;
  border-top: 1px solid var(--wbv-line-soft);
  border-bottom: 1px solid var(--wbv-line-soft);
  background: var(--wbv-surface);
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  font-weight: 500;
}
.wbv-history-table td {
  padding-top: 8px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--wbv-line-soft);
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-sm);
  vertical-align: middle;
}
.wbv-history-table tbody tr:last-child td {
  border-bottom: 0;
}
.wbv-history-table tbody tr.selected td {
  background: var(--wbv-accent-soft);
}
.wbv-history-month strong {
  color: var(--wbv-text);
  font-size: var(--wbv-font-sm);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.wbv-history-month span {
  margin-left: 6px;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
}
.wbv-bar-cell {
  display: grid;
  grid-template-columns: minmax(66px, auto) minmax(0, 1fr);
  align-items: center;
  gap: 14px;
}
.wbv-bar-cell .num {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.wbv-inline-bar {
  display: block;
  height: 4px;
  border-radius: 4px;
  background: var(--wbv-track);
  overflow: hidden;
}
.wbv-inline-bar i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--el-color-primary-light-3);
  transition: width 0.2s ease;
}
.wbv-inline-bar.is-money i {
  background: var(--el-color-warning-light-3);
}
.wbv-trend-notes {
  display: flex;
  justify-content: space-between;
  gap: 20px;
  padding: 8px 14px 10px;
  border-top: 1px solid var(--wbv-line-soft);
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  line-height: 1.5;
}
.wbv-table-empty {
  height: 140px;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-sm);
}

/* 月度明细 */
.wbv-detail-top {
  display: flex;
  align-items: stretch;
  justify-content: space-between;
  gap: 16px;
  padding: 0 12px;
  border-bottom: 1px solid var(--wbv-line-soft);
}
.wbv-subtabs {
  display: flex;
  align-items: stretch;
  gap: 18px;
}
.wbv-subtab {
  position: relative;
  padding: 9px 2px 8px;
  border: 0;
  background: transparent;
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-sm);
  cursor: pointer;
  white-space: nowrap;
}
.wbv-subtab:hover {
  color: var(--wbv-accent);
}
.wbv-subtab.active {
  color: var(--wbv-accent);
  font-weight: 600;
}
.wbv-subtab.active::after {
  position: absolute;
  right: 0;
  bottom: -1px;
  left: 0;
  height: 2px;
  background: var(--wbv-accent);
  content: "";
}
.wbv-subcount {
  margin-left: 4px;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  font-variant-numeric: tabular-nums;
}
.wbv-subtab.active .wbv-subcount {
  color: var(--wbv-accent);
}
.wbv-detail-note {
  display: flex;
  align-items: center;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  white-space: nowrap;
}
.wbv-detail-panel {
  min-width: 0;
}
.wbv-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  min-height: 44px;
  padding: 8px 12px;
}
.wbv-toolbar-left {
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
}
.wbv-select {
  width: 144px;
}
.wbv-filter-note {
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  line-height: 1.5;
}
.wbv-pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 8px 12px;
  border-top: 1px solid var(--wbv-line-soft);
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
}
.wbv-pager > .el-pagination {
  /* 浮动助手固定在视口右下；分页靠右时留出让位，避免被它挡住。 */
  margin-right: 68px;
}

/* 收费明细 */
.wbv-bill-wrap {
  min-height: 190px;
  overflow-x: auto;
}
.wbv-bill-table {
  width: 100%;
  min-width: 760px;
  border-collapse: collapse;
  table-layout: fixed;
}
.wbv-bill-table th,
.wbv-bill-table td {
  padding: 0 12px;
  text-align: left;
}
.wbv-bill-table th {
  height: 38px;
  border-top: 1px solid var(--wbv-line-soft);
  border-bottom: 1px solid var(--wbv-line-soft);
  background: var(--wbv-surface);
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  font-weight: 500;
}
.wbv-bill-table td {
  padding-top: 8px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--wbv-line-soft);
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-base);
}
.wbv-bill-table tbody tr:last-child td {
  border-bottom: 0;
}
.wbv-bill-table .align-right {
  text-align: right;
}
.wbv-bill-student {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.wbv-bill-student strong {
  overflow: hidden;
  color: var(--wbv-text);
  font-size: var(--wbv-font-base);
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.wbv-bill-amount {
  color: var(--wbv-text);
  font-weight: 600;
}
.wbv-paid {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--el-color-success);
  font-size: var(--wbv-font-sm);
  white-space: nowrap;
}
.wbv-paid i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: currentColor;
}
.wbv-row-link {
  padding: 2px 0;
  border: 0;
  background: transparent;
  color: var(--wbv-accent);
  font-size: var(--wbv-font-xs);
  cursor: pointer;
  white-space: nowrap;
}
.wbv-row-link:hover {
  color: var(--wbv-accent-hover);
}
.wbv-bill-empty {
  display: flex;
  height: 190px;
  align-items: center;
  justify-content: center;
}
.wbv-attendance-wrap {
  min-width: 0;
}

/* 上课情况：整页占满一屏，只有月网格滚动 */
/* 月度明细：仅表格与查询，整页不滚，表体内部滚动、分页固定底部 */
.wbv-page.is-detail {
  height: 100%;
  min-height: 0;
  overflow: hidden;
}
.wbv-page.is-detail > .wbv-head {
  flex: 0 0 auto;
}
.wbv-page.is-detail > .wbv-detail-card {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  min-height: 0;
}
.wbv-page.is-detail .wbv-detail-top,
.wbv-page.is-detail .wbv-toolbar,
.wbv-page.is-detail .wbv-pager {
  flex: 0 0 auto;
}
.wbv-page.is-detail .wbv-detail-panel {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}
.wbv-page.is-detail .wbv-detail-panel :deep(.ml-wrap),
.wbv-page.is-detail .wbv-bill-wrap {
  flex: 1 1 auto;
  min-height: 0;
  overflow: auto;
}
.wbv-page.is-detail .wbv-detail-panel :deep(.ml-table) {
  height: 100%;
}
.wbv-page.is-attendance {
  height: 100%;
  min-height: 0;
  overflow: hidden;
}
.wbv-page.is-attendance > .wbv-head {
  flex: 0 0 auto;
}
.wbv-page.is-attendance > .wbv-detail-card {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  min-height: 0;
}
.wbv-page.is-attendance .wbv-detail-top {
  flex: 0 0 auto;
}
.wbv-page.is-attendance .wbv-attendance-wrap {
  display: flex;
  flex: 1 1 auto;
  min-height: 0;
  overflow: hidden;
}

/* 上月漏点抽屉 */
.wbv-missed-content {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 0;
  color: var(--wbv-text);
}
.wbv-missed-note {
  margin: 0;
  padding: 12px 14px;
  border: 1px solid var(--wbv-line);
  border-radius: 6px;
  background: var(--wbv-surface);
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-sm);
  line-height: 1.6;
}
.wbv-drawer-pager {
  border: 1px solid var(--wbv-line);
  border-radius: 6px;
  background: var(--wbv-panel);
}

@media (max-width: 1200px) {
  .wbv-today-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (max-width: 860px) {
  .wbv-head {
    align-items: flex-start;
    flex-direction: column;
    gap: 12px;
  }
  .wbv-summary-band {
    grid-template-columns: minmax(0, 1fr);
    padding: 18px 20px;
  }
  .wbv-sum-cell {
    padding-right: 0;
  }
  .wbv-sum-cell + .wbv-sum-cell {
    margin-top: 18px;
    padding-top: 18px;
    padding-left: 0;
    border-top: 1px solid var(--wbv-line-soft);
    border-left: 0;
  }
  .wbv-trend-notes {
    flex-direction: column;
    gap: 5px;
  }
  .wbv-detail-top {
    align-items: flex-start;
    flex-direction: column;
    gap: 0;
    padding-bottom: 10px;
  }
  .wbv-detail-note {
    padding-bottom: 4px;
  }
  .wbv-toolbar {
    align-items: flex-start;
    flex-direction: column;
    gap: 8px;
  }
  .wbv-subtabs {
    gap: 16px;
  }
}
</style>
