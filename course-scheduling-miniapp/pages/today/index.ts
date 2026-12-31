/**
 * 今日点课页（OpenSpec tasks 4.1–4.4）：
 * 4.1 工作台概览一次取齐（fetchOverview），时间轴课次列表 + 今日/待点统计，无课空态；
 * 4.2 一键完成（completeLesson，备注 + ≤3 张图）与课后记录补录/修改（save/updateLessonNote）；
 * 4.3 部分上课（partialLesson，实上时长前端拦截 + 少上时长实时展示）；
 * 4.4 请假半屏表单（leaveLesson，reasonType/reasonDetail 必填 + ≤3 张图）。
 * 视觉骨架：docs/design/explorations/miniapp-prototype/index.html「今日」页。
 * 所有写操作防重入（submitting 先置位、try/finally 复位），业务失败由 request 层弹提示、
 * 页面 catch 兜底提示，不静默。
 */
import {
  completeLesson,
  fetchLessonDetail,
  leaveLesson,
  partialLesson,
  saveLessonNote,
  updateLessonNote,
  uploadImage
} from '../../api/lessons';
import { ackGuide } from '../../api/auth';
import { fetchOverview } from '../../api/workbench';
import { buildLessonStatusLabelMap, fetchEnums, fetchLeaveReasons } from '../../api/meta';
import { getTeacher } from '../../utils/auth';
import {
  CompleteLessonPayload,
  DictItem,
  LeaveLessonPayload,
  LessonAction,
  LessonNote,
  LessonNoteInput,
  LessonStatus,
  PartialLessonPayload
} from '../../types/index';
import {
  TodayLessonVm,
  calcDeductionCents,
  computeShortMinutes,
  countPendingToday,
  formatDateCn,
  formatYuan,
  fromLessonDetail,
  mergeNotePrefill,
  noteSaveChannel,
  parseActualMinutes,
  shouldShowMiniappGuide,
  toLessonVm,
  validateActualMinutes,
  validateLeaveForm,
  validateNoteForm
} from './helpers';

const MAX_IMAGES = 3;
const QUICK_MINUTES = [45, 60, 75];

interface QuickChip {
  value: number;
  active: boolean;
}

Page({
  data: {
    loading: true,
    loadFailed: false,
    displayDate: '',
    weekLabel: '',
    stats: { todayLessonCount: 0, monthPendingCount: 0, todoCount: 0, missedCount: 0 },
    pendingToday: 0,
    lessons: [] as TodayLessonVm[],

    // 半屏面板通用
    sheetVisible: false,
    sheetType: '', // complete | partial | leave | note
    sheetTitle: '',
    sheetSub: '',
    submitting: false,
    remark: '',
    images: [] as string[],

    // 部分上课
    currentPlanned: 0,
    minutesInput: '',
    quickChips: [] as QuickChip[],
    partialPreview: '',
    partialValid: false,
    partialNoteOpen: false,

    // 请假
    leaveReasons: [] as DictItem[],
    leaveReasonType: '',
    leaveReasonDetail: '',

    // 课后记录
    noteContent: '',
    noteHomework: '',
    noteFeedback: '',
    noteLoading: false,

    // 首次 4 格导览（tasks 3.2）
    guideVisible: false
  },

  /** 服务端枚举 code → label（不硬编码，本地非 data 字段） */
  labelMap: {} as Partial<Record<LessonStatus, string>>,
  currentLessonId: 0,
  /** 本次页面实例是否已自动判断过导览（避免 ack 失败后每次 onShow 重复弹） */
  guideAutoChecked: false,

  onShow() {
    this.refresh();
  },

  onPullDownRefresh() {
    this.refresh().then(() => wx.stopPullDownRefresh());
  },

  async refresh() {
    this.setData({ loading: this.data.lessons.length === 0, loadFailed: false });
    try {
      // 枚举与概览并行；枚举失败不影响课表展示（回退 statusLabel）
      const [enums, overview] = await Promise.all([
        fetchEnums().catch(() => undefined),
        fetchOverview()
      ]);
      this.labelMap = buildLessonStatusLabelMap(enums?.lessonStatus);
      const lessons = overview.todayLessons.map((l) => toLessonVm(l, this.labelMap));
      const d = formatDateCn(overview.date);
      this.setData({
        loading: false,
        displayDate: d.display,
        weekLabel: d.week,
        stats: overview.stats,
        lessons,
        pendingToday: countPendingToday(lessons)
      });
      // 首次进入且教师信息就绪（已绑定）且未记已读时才弹导览
      this.maybeShowGuide();
    } catch (e) {
      // request 层已弹错误提示，这里只置失败态供重试
      this.setData({ loading: false, loadFailed: true, lessons: [], pendingToday: 0 });
    }
  },

  onRetryTap() {
    this.refresh();
  },

  // ---------- 首次 4 格导览（tasks 3.2 / design D6） ----------

  /** 每个页面实例只自动判断一次：已读或教师信息未就绪均不展示 */
  maybeShowGuide() {
    if (this.guideAutoChecked) {
      return;
    }
    this.guideAutoChecked = true;
    if (shouldShowMiniappGuide(getTeacher())) {
      this.setData({ guideVisible: true });
    }
  },

  /** 关闭导览：立即隐藏；调 guide-ack(MINIAPP) 成功后由 ackGuide 写回本地缓存，失败静默不阻塞 */
  onGuideClose() {
    this.setData({ guideVisible: false });
    if (!getTeacher()) {
      return;
    }
    ackGuide('MINIAPP').catch(() => {
      // 失败静默：服务端未记已读，下次进入仍会提示；本次关闭不阻塞
    });
  },

  // ---------- 半屏面板打开 ----------

  findLesson(id: number): TodayLessonVm | undefined {
    return this.data.lessons.find((l) => l.lessonId === id);
  },

  idOf(e: WechatMiniprogram.TouchEvent): number {
    return Number(e.currentTarget.dataset.id);
  },

  onOpenComplete(e: WechatMiniprogram.TouchEvent) {
    const vm = this.findLesson(this.idOf(e));
    if (!vm || vm.status !== 'PENDING' || !vm.operable || this.data.submitting) {
      return;
    }
    this.currentLessonId = vm.lessonId;
    this.setData({
      sheetVisible: true,
      sheetType: 'complete',
      sheetTitle: '一键完成',
      sheetSub: `${vm.studentName} · ${vm.slotStart} - ${vm.slotEnd}`,
      remark: '',
      images: []
    });
  },

  onOpenPartial(e: WechatMiniprogram.TouchEvent) {
    const vm = this.findLesson(this.idOf(e));
    if (!vm || vm.status !== 'PENDING' || !vm.operable || this.data.submitting) {
      return;
    }
    this.currentLessonId = vm.lessonId;
    this.setData({
      sheetVisible: true,
      sheetType: 'partial',
      sheetTitle: '部分上课',
      sheetSub: `${vm.studentName} · ${vm.slotStart} - ${vm.slotEnd}`,
      remark: '',
      images: [],
      currentPlanned: vm.plannedMinutes,
      minutesInput: '',
      partialNoteOpen: false,
      noteContent: '',
      noteHomework: '',
      noteFeedback: '',
      ...this.partialPreviewOf(vm, parseActualMinutes('')),
      // 覆盖 partialPreviewOf 里基于旧 chips 的映射，保证与新计划时长一致
      quickChips: QUICK_MINUTES.filter((m) => m < vm.plannedMinutes).map((m) => ({
        value: m,
        active: false
      }))
    });
  },

  async onOpenLeave(e: WechatMiniprogram.TouchEvent) {
    const vm = this.findLesson(this.idOf(e));
    if (!vm || vm.status !== 'PENDING' || !vm.operable || this.data.submitting) {
      return;
    }
    this.currentLessonId = vm.lessonId;
    this.setData({
      sheetVisible: true,
      sheetType: 'leave',
      sheetTitle: '请假',
      sheetSub: `${vm.studentName} · ${vm.slotStart} - ${vm.slotEnd}`,
      remark: '',
      images: [],
      leaveReasonType: '',
      leaveReasonDetail: ''
    });
    // 原因类目来自服务端字典（启用项），首次打开拉取后缓存
    if (this.data.leaveReasons.length === 0) {
      try {
        const reasons = await fetchLeaveReasons();
        this.setData({ leaveReasons: reasons });
      } catch (err) {
        // request 层已提示
      }
    }
  },

  onOpenNote(e: WechatMiniprogram.TouchEvent) {
    const vm = this.findLesson(this.idOf(e));
    if (!vm || (vm.status !== 'COMPLETED' && vm.status !== 'PARTIAL') || this.data.submitting) {
      return;
    }
    this.currentLessonId = vm.lessonId;
    // 概览列表不含课后记录信息（hasNote 未知）：打开面板先拉详情预填历史内容
    const needPrefill = vm.hasNote === null;
    this.setData({
      sheetVisible: true,
      sheetType: 'note',
      sheetTitle: '课后记录',
      sheetSub: `${vm.studentName} · ${vm.slotStart} - ${vm.slotEnd}`,
      noteContent: vm.note?.content ?? '',
      noteHomework: vm.note?.homework ?? '',
      noteFeedback: vm.note?.feedback ?? '',
      noteLoading: needPrefill
    });
    if (needPrefill) {
      this.prefillNote(vm.lessonId);
    }
  },

  /**
   * 课次详情预填（契约 §7.2）：拉 LessonDetailVO.note 回填 content/homework/feedback，
   * 并把 hasNote/note 缓存进课次列表（此后保存走 update 通道，不再撞 40903）。
   * 失败不阻塞：保持空表单，提交按 save → 40903 回退 update 兜底。
   */
  async prefillNote(lessonId: number) {
    try {
      const detail = await fetchLessonDetail(lessonId);
      // 过期响应（面板已关闭或已切到其他课次）丢弃
      if (this.currentLessonId !== lessonId || this.data.sheetType !== 'note') {
        return;
      }
      const lessons = this.data.lessons.map((l) =>
        l.lessonId === detail.id ? { ...l, hasNote: detail.hasNote, note: detail.note } : l
      );
      const merged = mergeNotePrefill(
        {
          noteContent: this.data.noteContent,
          noteHomework: this.data.noteHomework,
          noteFeedback: this.data.noteFeedback
        },
        detail.note
      );
      this.setData({ lessons, ...merged, noteLoading: false });
    } catch (err) {
      // request 层已提示；预填失败保持空表单
      if (this.currentLessonId === lessonId && this.data.sheetType === 'note') {
        this.setData({ noteLoading: false });
      }
    }
  },

  // ---------- 表单交互 ----------

  /** 强制收起面板（提交成功路径用：此时 submitting 仍为 true，不能被 onCloseSheet 的保护拦截） */
  closeSheet() {
    this.setData({ sheetVisible: false, sheetType: '' });
  },

  onCloseSheet() {
    if (this.data.submitting) {
      return;
    }
    this.closeSheet();
  },

  noop() {},

  onRemarkInput(e: WechatMiniprogram.Input) {
    this.setData({ remark: e.detail.value });
  },

  onDetailInput(e: WechatMiniprogram.Input) {
    this.setData({ leaveReasonDetail: e.detail.value });
  },

  onNoteFieldInput(e: WechatMiniprogram.Input) {
    const field = String(e.currentTarget.dataset.field || '');
    if (field === 'noteContent' || field === 'noteHomework' || field === 'noteFeedback') {
      this.setData({ [field]: e.detail.value } as Record<string, string>);
    }
  },

  onReasonTap(e: WechatMiniprogram.TouchEvent) {
    this.setData({ leaveReasonType: String(e.currentTarget.dataset.code || '') });
  },

  partialPreviewOf(
    vm: TodayLessonVm,
    minutes: number | null
  ): { partialValid: boolean; partialPreview: string; quickChips: QuickChip[] } {
    const err = validateActualMinutes(minutes, vm.plannedMinutes);
    const valid = err === null;
    let preview = `实上时长需为 1 至 ${vm.plannedMinutes - 1} 分钟的整数`;
    if (valid) {
      const short = computeShortMinutes(vm.plannedMinutes, minutes as number);
      // 有单价快照 P 时按契约 §7.3.2 公式实时预览折价；无 P 退回提交后由服务端计算
      preview =
        vm.unitPrice != null
          ? `少上 ${short} 分钟 · 折价约 ¥${formatYuan(calcDeductionCents(short, vm.plannedMinutes, vm.unitPrice))}，并入收费单扣减`
          : `少上 ${short} 分钟 · 折价由服务端按单价快照计算，并入收费单扣减`;
    }
    return {
      partialValid: valid,
      partialPreview: preview,
      quickChips: this.data.quickChips.map((c) => ({ ...c, active: c.value === minutes }))
    };
  },

  onMinutesInput(e: WechatMiniprogram.Input) {
    const vm = this.findLesson(this.currentLessonId);
    if (!vm) {
      return;
    }
    const raw = e.detail.value;
    this.setData({ minutesInput: raw, ...this.partialPreviewOf(vm, parseActualMinutes(raw)) });
  },

  onQuickTap(e: WechatMiniprogram.TouchEvent) {
    const vm = this.findLesson(this.currentLessonId);
    if (!vm) {
      return;
    }
    const minutes = Number(e.currentTarget.dataset.minutes);
    const raw = String(minutes);
    this.setData({ minutesInput: raw, ...this.partialPreviewOf(vm, minutes) });
  },

  onTogglePartialNote() {
    this.setData({ partialNoteOpen: !this.data.partialNoteOpen });
  },

  onAddImage() {
    const remain = MAX_IMAGES - this.data.images.length;
    if (remain <= 0) {
      wx.showToast({ title: `最多 ${MAX_IMAGES} 张图片`, icon: 'none' });
      return;
    }
    wx.chooseMedia({
      count: remain,
      mediaType: ['image'],
      success: (res) => {
        const paths = res.tempFiles.map((f) => f.tempFilePath);
        this.setData({ images: [...this.data.images, ...paths].slice(0, MAX_IMAGES) });
      }
    });
  },

  onDeleteImage(e: WechatMiniprogram.TouchEvent) {
    const index = Number(e.currentTarget.dataset.index);
    const images = this.data.images.slice();
    images.splice(index, 1);
    this.setData({ images });
  },

  // ---------- 提交 ----------

  /** 防重入 + 失败提示兜底（request 层已提示，重复弹会覆盖为同一文案，不静默） */
  async runSubmit(fn: () => Promise<void>) {
    if (this.data.submitting) {
      return;
    }
    this.setData({ submitting: true });
    try {
      await fn();
    } catch (err) {
      const message = (err as { message?: string })?.message || '操作失败，请稍后重试';
      wx.showToast({ title: message, icon: 'none' });
    } finally {
      this.setData({ submitting: false });
    }
  },

  /** 逐张上传面板图片 → attachmentIds（单课次 ≤3，契约 §12.1） */
  async uploadSheetImages(): Promise<number[]> {
    const paths = this.data.images;
    if (!paths.length) {
      return [];
    }
    wx.showLoading({ title: '上传图片…', mask: true });
    try {
      const ids: number[] = [];
      for (const path of paths) {
        const uploaded = await uploadImage(path);
        ids.push(uploaded.id);
      }
      return ids;
    } finally {
      wx.hideLoading();
    }
  },

  /** 课后记录三项（部分上课可随单提交；全空返回 null 表示不带 note） */
  collectNoteInput(): LessonNoteInput | null {
    const content = this.data.noteContent.trim();
    const homework = this.data.noteHomework.trim();
    const feedback = this.data.noteFeedback.trim();
    if (!content && !homework && !feedback) {
      return null;
    }
    return { content, homework, feedback };
  },

  /** 操作成功后本地刷新该课次与统计（不再整页重拉） */
  applyAction(action: LessonAction) {
    const detail = action.lesson;
    const next = fromLessonDetail(detail, this.labelMap);
    const prev = this.findLesson(detail.id);
    const wasPending = !!prev && prev.status === 'PENDING';
    const lessons = this.data.lessons.map((l) => (l.lessonId === detail.id ? next : l));
    this.setData({
      lessons,
      pendingToday: countPendingToday(lessons),
      stats: {
        ...this.data.stats,
        monthPendingCount:
          wasPending && next.status !== 'PENDING'
            ? Math.max(0, this.data.stats.monthPendingCount - 1)
            : this.data.stats.monthPendingCount
      }
    });
  },

  onSubmitComplete() {
    const vm = this.findLesson(this.currentLessonId);
    if (!vm || vm.status !== 'PENDING' || !vm.operable) {
      return;
    }
    this.runSubmit(async () => {
      const attachmentIds = await this.uploadSheetImages();
      const payload: CompleteLessonPayload = {};
      const remark = this.data.remark.trim();
      if (remark) {
        payload.remark = remark;
      }
      if (attachmentIds.length) {
        payload.attachmentIds = attachmentIds;
      }
      const action = await completeLesson(vm.lessonId, payload);
      this.applyAction(action);
      this.closeSheet();
      wx.showToast({ title: '已完成 · 可补录课后记录', icon: 'none' });
    });
  },

  onSubmitPartial() {
    const vm = this.findLesson(this.currentLessonId);
    if (!vm || vm.status !== 'PENDING' || !vm.operable) {
      return;
    }
    const minutes = parseActualMinutes(this.data.minutesInput);
    const err = validateActualMinutes(minutes, vm.plannedMinutes);
    if (err) {
      wx.showToast({ title: err, icon: 'none' });
      return;
    }
    const noteErr = validateNoteForm(
      this.data.noteContent,
      this.data.noteHomework,
      this.data.noteFeedback
    );
    if (noteErr && this.data.partialNoteOpen) {
      wx.showToast({ title: noteErr, icon: 'none' });
      return;
    }
    this.runSubmit(async () => {
      const attachmentIds = await this.uploadSheetImages();
      const payload: PartialLessonPayload = { actualMinutes: minutes as number };
      const remark = this.data.remark.trim();
      if (remark) {
        payload.remark = remark;
      }
      if (attachmentIds.length) {
        payload.attachmentIds = attachmentIds;
      }
      const note = this.collectNoteInput();
      if (note) {
        payload.note = note;
      }
      const action = await partialLesson(vm.lessonId, payload);
      this.applyAction(action);
      this.closeSheet();
      const ded = action.lesson.deductionAmount;
      wx.showToast({
        title: ded > 0 ? `已登记部分上课 · 折价 ¥${formatYuan(ded)}` : '已登记部分上课',
        icon: 'none'
      });
    });
  },

  onSubmitLeave() {
    const vm = this.findLesson(this.currentLessonId);
    if (!vm || vm.status !== 'PENDING' || !vm.operable) {
      return;
    }
    const err = validateLeaveForm(
      this.data.leaveReasonType,
      this.data.leaveReasonDetail,
      this.data.leaveReasons.map((r) => r.code)
    );
    if (err) {
      wx.showToast({ title: err, icon: 'none' });
      return;
    }
    this.runSubmit(async () => {
      const attachmentIds = await this.uploadSheetImages();
      const payload: LeaveLessonPayload = {
        reasonType: this.data.leaveReasonType,
        reasonDetail: this.data.leaveReasonDetail.trim()
      };
      const remark = this.data.remark.trim();
      if (remark) {
        payload.remark = remark;
      }
      if (attachmentIds.length) {
        payload.attachmentIds = attachmentIds;
      }
      const action = await leaveLesson(vm.lessonId, payload);
      this.applyAction(action);
      this.closeSheet();
      wx.showToast({ title: '已请假 · 已生成 1 节待排', icon: 'none' });
    });
  },

  onSubmitNote() {
    const vm = this.findLesson(this.currentLessonId);
    if (!vm || (vm.status !== 'COMPLETED' && vm.status !== 'PARTIAL')) {
      return;
    }
    const err = validateNoteForm(
      this.data.noteContent,
      this.data.noteHomework,
      this.data.noteFeedback
    );
    if (err) {
      wx.showToast({ title: err, icon: 'none' });
      return;
    }
    this.runSubmit(async () => {
      const input = this.collectNoteInput() as LessonNoteInput;
      let saved: LessonNote;
      // 保存通道：hasNote 明确（true=有记录）直接定；false 或预填失败未知先 save
      if (noteSaveChannel(vm.hasNote) === 'update') {
        saved = await updateLessonNote(vm.lessonId, input);
      } else {
        try {
          saved = await saveLessonNote(vm.lessonId, input);
        } catch (e) {
          // hasNote 未知（详情预填失败）：首次保存撞 40903（已有记录）时回退为修改
          if ((e as { code?: number })?.code === 40903) {
            saved = await updateLessonNote(vm.lessonId, input);
          } else {
            throw e;
          }
        }
      }
      const lessons = this.data.lessons.map((l) =>
        l.lessonId === vm.lessonId ? { ...l, hasNote: true, note: saved } : l
      );
      this.setData({ lessons });
      this.closeSheet();
      wx.showToast({ title: '课后记录已保存', icon: 'none' });
    });
  }
});
