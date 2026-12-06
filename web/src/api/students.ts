/** 学员/教练/续费/调整 API（PRD 附录 A：/students、/coaches） */
import { get, post, put, del } from './request'
import type {
  AdjustLog, Coach, CoachSave, ConsumeResult, Consumption, ConsumptionQuery,
  PageData, PointAddResult, PointLog, Renewal, RenewInput, RenewResult, Student, StudentDetail, StudentQuery, StudentSave,
} from '@/types'

export const studentApi = {
  list: (q: Partial<StudentQuery>) =>
    get<PageData<Student>>('/students', { pageNum: 1, pageSize: 20, ...q }),

  detail: (id: number) => get<StudentDetail>(`/students/${id}`),

  create: (data: StudentSave) => post<Student>('/students', data),

  update: (id: number, data: StudentSave) => put<Student>(`/students/${id}`, data),

  /** 归档删除（PRD 4.3：逻辑删除） */
  archive: (id: number) => del<null>(`/students/${id}`),

  renewals: (id: number) => get<Renewal[]>(`/students/${id}/renewals`),

  consumptions: (id: number) => get<Consumption[]>(`/students/${id}/consumptions`),

  adjustLogs: (id: number) => get<AdjustLog[]>(`/students/${id}/adjust-logs`),

  /** 续费（事务：课时累加 + 到期更新 + 留痕，PRD 4.5） */
  renew: (id: number, data: RenewInput) => post<RenewResult>(`/students/${id}/renew`, data),

  /** 课时调整（原因必填 + 留痕，PRD 4.6） */
  adjust: (id: number, delta: number, reason: string) =>
    post<{ beforeCount: number; afterCount: number }>(`/students/${id}/adjust`, { delta, reason }),

  /** 增加积分（PRD FR-15：写流水；教练仅所带学员） */
  addPoints: (id: number, points: number, remark: string) =>
    post<PointAddResult>(`/students/${id}/points/add`, { points, remark }),

  /** 积分流水（倒序分页） */
  pointLogs: (id: number, pageNum = 1, pageSize = 20) =>
    get<PageData<PointLog>>(`/students/${id}/point-logs`, { pageNum, pageSize }),

  /** 批量指派教练（PRD 4.4） */
  assignCoach: (studentIds: number[], coachId: number | null) =>
    post<null>('/students/assign-coach', { studentIds, coachId }),
}

export const coachApi = {
  list: (keyword?: string) => get<Coach[]>('/coaches', { keyword }),

  create: (data: CoachSave) => post<Coach>('/coaches', data),

  update: (id: number, data: CoachSave) => put<Coach>(`/coaches/${id}`, data),

  /** 教练名下学员（教练数据范围验证用） */
  students: (id: number) => get<Student[]>(`/coaches/${id}/students`),
}

/** 批量消课相关（PRD 附录 A：/consumptions） */
export const consumptionApi = {
  /** 批量消课前预检：当日已消课提示数据 + 本次可获得的每日上课积分（PRD 4.7.1 规则 4、4.13 规则 2） */
  precheck: (studentIds: number[]) =>
    post<{ name: string; lessonCount: number; todayCount: number; pointReward: number }[]>('/consumptions/precheck', { studentIds }),

  /** 批量消课：任一失败整批回滚（PRD 6.5.1） */
  batchConsume: (studentIds: number[]) =>
    post<ConsumeResult[]>('/consumptions/batch', { studentIds }),

  list: (q: Partial<ConsumptionQuery>) =>
    get<PageData<Consumption>>('/consumptions', { pageNum: 1, pageSize: 20, ...q }),

  today: () => get<number>('/consumptions/today'),
}
