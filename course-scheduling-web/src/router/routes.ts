import type { RouteRecordRaw } from 'vue-router'

declare module 'vue-router' {
  interface RouteMeta {
    /** 页面标题（写入 document.title；布局顶栏展示） */
    title?: string
    /** 页面副标题（AdminLayout 顶栏展示） */
    desc?: string
    /** 公开页（无需登录） */
    public?: boolean
    /** 路由区：auth 登录页 / admin 管理后台 / workbench 工作台 */
    area?: 'auth' | 'admin' | 'workbench'
  }
}

export const routes: RouteRecordRaw[] = [
  { path: '/', redirect: '/admin/analytics' },
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/auth/LoginView.vue'),
    meta: { public: true, area: 'auth', title: '登录' },
  },
  {
    path: '/admin',
    name: 'admin',
    component: () => import('@/layouts/AdminLayout.vue'),
    redirect: '/admin/analytics',
    meta: { area: 'admin' },
    children: [
      {
        path: 'analytics',
        name: 'admin-dashboard',
        component: () => import('@/views/admin/DashboardView.vue'),
        meta: { title: '统计看板', desc: '按月汇总课次进度与实收' },
      },
      {
        path: 'students',
        name: 'admin-students',
        component: () => import('@/views/admin/StudentsView.vue'),
        meta: {
          title: '学生管理',
          desc: '单价按「学生 + 学科」记录；暂停 / 结课 / 退课在档案上操作，每次变更留痕',
        },
      },
      {
        path: 'paused',
        name: 'admin-paused',
        component: () => import('@/views/admin/PausedStudentsView.vue'),
        meta: {
          title: '停课与待复课',
          desc: '集中查看暂停学生及待复课课次，恢复后转入顺延待补',
        },
      },
      {
        path: 'schedule',
        name: 'admin-schedule',
        component: () => import('@/views/admin/ScheduleView.vue'),
        meta: {
          title: '排课管理',
          desc: '按学科整月排课；拖入月历格子即排课，保存时统一校验冲突并同步收费单',
        },
      },
      {
        path: 'lessons',
        name: 'admin-lessons',
        component: () => import('@/views/admin/LessonsView.vue'),
        meta: {
          title: '课次管理',
          desc: '按时间查看全部学科课次；纠错仅限已完成、部分上课与请假之间互改；支持补录课后记录',
        },
      },
      {
        path: 'slots',
        name: 'admin-slots',
        component: () => import('@/views/admin/SlotsView.vue'),
        meta: {
          title: '时段模板',
          desc: '月历列头使用的时段；修改只影响以后排课，已排课次保留当时的时间快照',
        },
      },
      {
        path: 'bills',
        name: 'admin-bills',
        component: () => import('@/views/admin/BillsView.vue'),
        meta: {
          title: '收费单',
          desc: '每生每月一张，内部分学科明细；金额 = 各科节数 × 单价快照 − 上月少上折价',
        },
      },
      {
        path: 'refunds',
        name: 'admin-refunds',
        component: () => import('@/views/admin/RefundsView.vue'),
        meta: {
          title: '退费单',
          desc: '退课整退结算生成；未挂账的少上折价线下转账后在此处理',
        },
      },
      {
        path: 'operation-logs',
        name: 'admin-operation-logs',
        component: () => import('@/views/admin/OperationLogsView.vue'),
        meta: { title: '操作记录', desc: '按时间、学生、对象与动作追溯全部业务操作留痕' },
      },
      {
        path: 'subjects',
        name: 'admin-subjects',
        component: () => import('@/views/admin/SubjectsView.vue'),
        meta: {
          title: '学科管理',
          desc: '学科由系统统一开通，当前仅语文；暂不支持在此增删改',
        },
      },
      {
        path: 'feedback-inbox',
        name: 'admin-feedback-inbox',
        component: () => import('@/views/admin/feedback/FeedbackInboxView.vue'),
        meta: {
          title: '开发者收件箱',
          desc: '使用反馈处理：查看 AI 追问与用户补充，更新状态并回复用户',
        },
      },
    ],
  },
  {
    path: '/workbench',
    name: 'workbench',
    component: () => import('@/layouts/WorkbenchLayout.vue'),
    meta: { area: 'workbench' },
    children: [
      {
        path: '',
        name: 'workbench-home',
        component: () => import('@/views/workbench/WorkbenchView.vue'),
        meta: { title: '今日工作台', desc: '今天要上的课与本月待办' },
      },
    ],
  },
  { path: '/:pathMatch(.*)*', name: 'not-found', redirect: '/' },
]
