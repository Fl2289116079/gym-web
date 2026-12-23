/** 学员/教练/续费/调整/消课 API（PRD 附录 A：/students、/coaches、/consumptions） */
import { get, post, put, del, download } from './request'
import type {
  AccountDeleteResult, AdjustLog, Coach, CoachCreateResult, CoachSave, ConsumeItem, ConsumePrecheckItem, ConsumeResult, Consumption, ConsumptionQuery,
  PageData, PointAddResult, PointLog, Renewal, RenewInput, RenewResult, Student, StudentClass, StudentDetail, StudentImportResult, StudentLeaveResult, StudentQuery,
  StudentSave,
} from '@/types'

export const studentApi = {
  list: (q: Partial<StudentQuery>) =>
    get<PageData<Student>>('/students', { pageNum: 1, pageSize: 20, ...q }),

  /** 设置学员的课程时间（v1.5.0）：覆盖式选择固定班级，返回学员的全部班级 */
  setClasses: (id: number, classIds: number[]) => put<StudentClass[]>(`/students/${id}/classes`, { classIds }),

  /**
   * 取出筛选条件下的全部学员（逐页取完）。后端单页上限是 100，
   * 消课工作台、记录筛选、排课选人这类不分页的场景不能只取第一页，否则学员超过 100 人后后面的选不到。
   */
  listAll: async (q: Partial<StudentQuery> = {}): Promise<Student[]> => {
    const list: Student[] = []
    // 50 页 × 100 条的上限只为防御接口异常时死循环
    for (let pageNum = 1; pageNum <= 50; pageNum++) {
      const data = await studentApi.list({ ...q, pageNum, pageSize: 100 })
      list.push(...data.list)
      if (data.list.length === 0 || list.length >= data.total) break
    }
    return list
  },

  detail: (id: number) => get<StudentDetail>(`/students/${id}`),

  /** 新增学员，返回学员 ID（Long 全局序列化为字符串）；学员账号随档案自动开通 */
  create: (data: StudentSave) => post<string>('/students', data),

  update: (id: number, data: StudentSave) => put<null>(`/students/${id}`, data),

  /** 归档删除（PRD 4.3：逻辑删除） */
  archive: (id: number) => del<null>(`/students/${id}`),

  renewals: (id: number) => get<Renewal[]>(`/students/${id}/renewals`),

  consumptions: (id: number) => get<Consumption[]>(`/students/${id}/consumptions`),

  adjustLogs: (id: number) => get<AdjustLog[]>(`/students/${id}/adjust-logs`),

  /** 续费（事务：课时累加 + 到期更新 + 留痕，PRD 4.5；不限次学员只延长有效期） */
  renew: (id: number, data: RenewInput) => post<RenewResult>(`/students/${id}/renew`, data),

  /** 课时调整（原因必填 + 留痕，PRD 4.6；不限次学员不可调整） */
  adjust: (id: number, delta: number, reason: string) =>
    post<{ beforeCount: number; afterCount: number }>(`/students/${id}/adjust`, { delta, reason }),

  /** 消课签到处给学员记当天请假（v1.9.0）：与课程详情补记请假同口径，原因选填 */
  leaveToday: (id: number, reason?: string) =>
    post<StudentLeaveResult>(`/students/${id}/leave-today`, { reason }),

  /** 增加积分（PRD FR-15：写流水；教练仅所带学员） */
  addPoints: (id: number, points: number, remark: string) =>
    post<PointAddResult>(`/students/${id}/points/add`, { points, remark }),

  /** 扣减积分（v1.2.0：余额不足时后端拒绝） */
  deductPoints: (id: number, points: number, remark: string) =>
    post<PointAddResult>(`/students/${id}/points/deduct`, { points, remark }),

  /** 积分流水（倒序分页） */
  pointLogs: (id: number, pageNum = 1, pageSize = 20) =>
    get<PageData<PointLog>>(`/students/${id}/point-logs`, { pageNum, pageSize }),

  /**
   * 批量指派教练（PRD 4.4）。v1.4.0 起是累加式：学员原有归属不变，这名教练加入归属集合。
   * 返回本次新增归属的学员数（已在名下的跳过）。
   */
  assignCoach: (studentIds: number[], coachId: number) =>
    post<number>('/students/assign-coach', { studentIds, coachId }),

  /**
   * 批量取消某教练的学员归属（v1.4.0，指派弹窗里取消勾选）。
   * 学员移除后必须至少还有一名教练，否则后端整批不动并提示先指派新教练。
   */
  unassignCoach: (studentIds: number[], coachId: number) =>
    post<number>('/students/unassign-coach', { studentIds, coachId }),

  /** 下载空白的学员导入模板（xlsx）：列出系统录入学员所需的全部类目，附填写说明 */
  importTemplate: () => download('/students/import-template', undefined, '学员导入模板.xlsx'),

  /** 上传填写好的模板导入学员。整份文件原子：任意一行有错则一行都不导入，错误按行返回；
   *  超管须传 branchId 指定目标分馆，分馆长固定本馆（v1.6.0） */
  importStudents: (file: File, branchId?: number) => {
    const form = new FormData()
    form.append('file', file)
    if (branchId != null) form.append('branchId', String(branchId))
    return post<StudentImportResult>('/students/import', form)
  },

  /** 为存量学员开通学员端账号：账号=姓名（重名自动加序号），初始密码 123（v1.2.0） */
  openAccount: (id: number) =>
    post<{ username: string; initialPassword: string }>(`/students/${id}/account`),
}

export const coachApi = {
  /** branchId 按分馆筛选（v1.5.0，仅超管有效） */
  list: (keyword?: string, branchId?: number | null) => get<Coach[]>('/coaches', { keyword, branchId: branchId ?? undefined }),

  create: (data: CoachSave) => post<CoachCreateResult>('/coaches', data),

  /** 停用/启用走查询参数 status（后端 @RequestParam），v1.7.1 修复放 body 里被忽略导致停用无效 */
  update: (id: number, data: CoachSave, status?: number) =>
    put<Coach>(`/coaches/${id}`, data, status === undefined ? undefined : { status }),

  /** 教练名下学员（教练数据范围验证用；v1.4.0 起学员可归属多名教练） */
  students: (id: number) => get<Student[]>(`/coaches/${id}/students`),

  /** 超管删除教练（v1.4.0）：需超管登录密码；名下学员全部释放，今日及之后的排课一并取消 */
  remove: (id: number, password: string) =>
    post<AccountDeleteResult>(`/coaches/${id}/delete`, { password }),
}

/** 批量消课相关（PRD 附录 A：/consumptions） */
export const consumptionApi = {
  /** 消课前预检：当日已消课提示、每日上课积分、是否不限次（PRD 4.7.1 规则 4、4.13 规则 2） */
  precheck: (studentIds: number[]) =>
    post<ConsumePrecheckItem[]>('/consumptions/precheck', { studentIds }),

  /** 批量消课：逐人带本次消课数（缺省 1）；任一失败整批回滚（PRD 6.5.1） */
  batchConsume: (items: ConsumeItem[]) =>
    post<ConsumeResult[]>('/consumptions/batch', { items }),

  list: (q: Partial<ConsumptionQuery>) =>
    get<PageData<Consumption>>('/consumptions', { pageNum: 1, pageSize: 20, ...q }),

  today: () => get<number>('/consumptions/today'),

  /** 补记请假（v1.10.0）：对自动签到产生的记录直接退回课时与积分，返回提示文案 */
  leaveRecord: (id: number, reason?: string) =>
    post<string>(`/consumptions/${id}/leave`, { reason }),

  /** 撤回（v2.2.0）：对批量消课产生的记录退回课时与积分并删除，返回提示文案 */
  revoke: (id: number) => post<string>(`/consumptions/${id}/revoke`),
}
