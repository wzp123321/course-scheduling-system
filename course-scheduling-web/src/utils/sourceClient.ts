export type ClientArea = 'admin' | 'workbench'

export type SourceClient = 'web-admin' | 'web-workbench'

let currentArea: ClientArea = 'admin'

/** 路由守卫在导航开始前标记当前路由区 */
export const setClientArea = (area: ClientArea): void => {
  currentArea = area
};

export const getClientArea = (): ClientArea => {
  return currentArea
};

/** 当前路由区 → 契约 §1.5 的 X-Source-Client 取值（登录页等非工作台区域归为 web-admin） */
export const getSourceClient = (): SourceClient => {
  return currentArea === 'workbench' ? 'web-workbench' : 'web-admin'
};
