/** 学科只读列表项（契约 §4.1 GET /api/subjects） */
export interface SubjectVO {
  id: number
  name: string
  enabled: boolean
  sortOrder: number
  studentCount: number
  /** 当前教师名下该学科在读/暂停学生单价区间下限（分）；无数据为 null */
  priceMin: number | null
  /** 当前教师名下该学科在读/暂停学生单价区间上限（分）；无数据为 null */
  priceMax: number | null
}
