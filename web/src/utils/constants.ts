/** 全站通用颜色与判定（v1.4.0）：学员端与各管理页共用，避免各处各写一套色值 */

/** 「未设置所属教练」学员的蓝色标注：教练账号被超管删除后，名下学员全部释放并标蓝 */
export const NO_COACH_COLOR = '#0066D6'

/** 未设置教练时的占位文案 */
export const NO_COACH_LABEL = '未设置'

/** 积分数字颜色（v1.4.0 按需求提高饱和度，由原来的暗橙 #D48806 调整） */
export const POINT_COLOR = '#FF6B00'

/** 学员是否「未设置所属教练」：服务端给了 noCoach 就以它为准，否则按归属集合判断 */
export function hasNoCoach(s: { coachId?: number | null; coachIds?: number[]; noCoach?: boolean }): boolean {
  if (typeof s.noCoach === 'boolean') return s.noCoach
  return coachIdsOf(s).length === 0
}

/** 学员当前的归属教练 ID 集合（老数据只有主教练 coachId；non_null 序列化下空集合可能拿到 undefined） */
export function coachIdsOf(s: { coachId?: number | null; coachIds?: number[] }): number[] {
  if (s.coachIds && s.coachIds.length > 0) return s.coachIds
  return s.coachId ? [s.coachId] : []
}
