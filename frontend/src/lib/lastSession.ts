const KEY = 'celebrate.lastSession'

export function rememberSession(id: string) {
  try {
    localStorage.setItem(KEY, id)
  } catch {
    /* 저장소를 쓸 수 없으면 무시 */
  }
}

export function lastSessionId(): string | null {
  try {
    return localStorage.getItem(KEY)
  } catch {
    return null
  }
}
