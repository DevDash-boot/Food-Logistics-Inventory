// 화면이 보일 때만 되풀이하는 조회. 숨겨진 동안은 쉬고 다시 보이면 바로 한 번 읽는다
export function pollWhileVisible(load, interval) {
  let last = 0
  const run = () => {
    if (document.hidden) {
      return
    }
    last = Date.now()
    load()
  }
  // 창을 자주 오갈 때의 연속 조회 방지
  const onVisible = () => Date.now() - last >= interval && run()

  run()
  const timer = setInterval(run, interval)
  document.addEventListener('visibilitychange', onVisible)
  return () => {
    clearInterval(timer)
    document.removeEventListener('visibilitychange', onVisible)
  }
}
