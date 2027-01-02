import { ElMessage } from 'element-plus';
import { useRouter } from 'vue-router';
import { transferRefundPending } from '@/api/billing';
import { ApiError } from '@/api/error';
import { formatYuan } from '@/utils/money';
import type { OpConfirmPayload } from '@/types/common';
import type { WorkbenchLessonVO } from '@/types/workbench';
import type { RefundPendingVO } from '@/types/billing';
import type { DetailView } from './useWorkbenchView';
import type { WorkbenchModel } from './useWorkbenchModel';

/** 工作台办理动作：课次办理弹窗、批量办理、转账确认、管理端快捷跳转 */
export const useWorkbenchActions = (deps: {
  model: Pick<WorkbenchModel,
    'completeState' | 'partialState' | 'leaveState' | 'batchState' | 'transferState' | 'billDetailState' |
    'toActionTarget' | 'refreshAll'>;
  setView: (view: 'today' | 'overview' | DetailView | 'students') => Promise<void>;
}) => {
  const { model, setView } = deps;
  const router = useRouter();
  const { completeState, partialState, leaveState, batchState, transferState, billDetailState,
    toActionTarget, refreshAll } = model;

  const openComplete = (lesson: WorkbenchLessonVO): void => {
    completeState.target = toActionTarget(lesson);
    completeState.visible = true;
  };
  const openPartial = (lesson: WorkbenchLessonVO): void => {
    partialState.target = toActionTarget(lesson);
    partialState.visible = true;
  };
  const openLeave = (lesson: WorkbenchLessonVO): void => {
    leaveState.target = toActionTarget(lesson);
    leaveState.visible = true;
  };
  const openBatch = (action: 'COMPLETED' | 'LEAVE', lessonIds: number[]): void => {
    batchState.action = action;
    batchState.lessonIds = lessonIds;
    batchState.visible = true;
  };
  const onBatchChanged = (): void => {
    batchState.visible = false;
    batchState.lessonIds = [];
    void refreshAll();
  };
  const onBatchComplete = (lessonIds: number[]): void => openBatch('COMPLETED', lessonIds);
  const onBatchLeave = (lessonIds: number[]): void => openBatch('LEAVE', lessonIds);
  const openTransfer = (todo: RefundPendingVO): void => {
    transferState.todo = todo;
    transferState.visible = true;
  };
  const openLegacyPending = (): void => {
    void router.push({ name: 'admin-lessons', query: { open: 'legacy' } });
  };
  const openDeferredPending = (): void => {
    void router.push({ name: 'admin-lessons', query: { open: 'deferred' } });
  };
  const openPausedStudents = (): void => {
    void router.push({ name: 'admin-paused' });
  };
  const openBillDetail = (billId: number): void => {
    billDetailState.billId = billId;
    billDetailState.visible = true;
  };
  const goMonthCourse = (): void => {
    void setView('detail-course');
  };
  const onActionChanged = async (): Promise<void> => {
    await refreshAll();
  };

  const onTransferConfirm = async (payload: OpConfirmPayload): Promise<void> => {
    const todo = transferState.todo;
    if (!todo || transferState.loading) return;
    transferState.loading = true;
    try {
      await transferRefundPending(todo.id, {
        remark: payload.remark,
        attachmentIds: payload.attachmentIds,
      });
      ElMessage.success(
        `已标记转账：${todo.studentName} ${formatYuan(todo.amount)}`,
      );
      transferState.visible = false;
      await refreshAll();
    } catch (err) {
      if (err instanceof ApiError && err.code === 42205) {
        transferState.visible = false;
        await refreshAll();
      }
    } finally {
      transferState.loading = false;
    }
  };

  return {
    openComplete, openPartial, openLeave, openBatch, onBatchChanged,
    onBatchComplete, onBatchLeave, openTransfer, openLegacyPending,
    openDeferredPending, openPausedStudents, openBillDetail, goMonthCourse,
    onActionChanged, onTransferConfirm,
  };
};
