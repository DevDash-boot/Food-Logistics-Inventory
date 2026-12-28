// 피킹·적치 작업을 읽어 지게차가 기다릴 곳과 새로 옮길 실적을 가려낸다. API 함수는 밖에서 받는다
const OPEN = ['IN_PROGRESS', 'PENDING']

export function createJobFeed(api) {
  // 앞서 본 작업. 피킹은 작업 id별 주문 번호, 적치는 작업 id별 처리 줄과 남은 수량
  let picks = new Map()
  let puts = new Map()
  let started = false
  let busy = false
  const names = new Map()

  // 피킹 줄에는 상품명이 없어 할당과 주문 상세를 맞춰 찾는다
  async function productNames(orderId) {
    if (!names.has(orderId)) {
      try {
        const [allocations, order] = await Promise.all([api.allocations(orderId), api.order(orderId)])
        const byLine = new Map(order.lines.map((line) => [line.id, line.productName]))
        names.set(orderId, new Map(allocations.map((item) => [item.id, byLine.get(item.outboundLineId)])))
      } catch {
        return new Map()
      }
    }
    return names.get(orderId)
  }

  async function pickJob(task, line, quantity) {
    const product = (await productNames(task.outboundOrderId)).get(line.allocationId) ?? '-'
    const { locationCode, lotNumber, expirationDate, shortReason } = line
    return { role: 'pick', taskId: task.id, orderId: task.outboundOrderId, locationCode, product, lotNumber, expirationDate, quantity, shortReason }
  }

  const inOrder = (lines) => [...lines].sort((a, b) => a.pickSequence - b.pickSequence)

  async function readPicks() {
    const open = (await Promise.all(OPEN.map((status) => api.picking(status)))).flat()
    const next = new Map(open.map((task) => [task.id, task.outboundOrderId]))
    const moves = []
    const skipped = []
    for (const [taskId, orderId] of picks) {
      if (next.has(taskId)) {
        continue
      }
      const task = await api.pickingOf(orderId)
      if (task?.pickingStatus === 'COMPLETED') {
        for (const line of inOrder(task.lines)) {
          ;(line.quantity > 0 ? moves : skipped).push(await pickJob(task, line, line.quantity))
        }
      }
    }
    const first = open.find((task) => task.lines.length > 0)
    const head = first && inOrder(first.lines)[0]
    const waiting = head ? await pickJob(first, head, head.allocatedQuantity) : null
    // 모두 읽은 뒤에 기억을 바꿔, 중간에 실패하면 다음 조회에서 다시 가려낸다
    picks = next
    return { waiting, moves, skipped }
  }

  async function readPuts() {
    const open = (await Promise.all(OPEN.map((status) => api.putaways(status)))).flat()
    const next = new Map()
    const moves = []
    const details = new Map()
    const read = async (taskId) => {
      if (!details.has(taskId)) {
        details.set(taskId, await api.putaway(taskId))
      }
      return details.get(taskId)
    }
    const collect = (task, seen) => {
      task.lines
        .filter((line) => !seen.has(line.lineId))
        .sort((a, b) => a.lineId - b.lineId)
        .forEach((line) => moves.push({ ...putJob(task), locationCode: line.locationCode, quantity: line.quantity }))
      return new Set(task.lines.map((line) => line.lineId))
    }

    for (const item of open) {
      const before = puts.get(item.taskId)
      if (before && before.remaining === item.remainingQuantity) {
        next.set(item.taskId, before)
        continue
      }
      let seen = new Set()
      if (item.status === 'IN_PROGRESS') {
        const task = await read(item.taskId)
        // 화면에 들어올 때 이미 있던 줄은 다시 옮기지 않는다
        seen = started ? collect(task, before?.seen ?? seen) : new Set(task.lines.map((line) => line.lineId))
      }
      next.set(item.taskId, { seen, remaining: item.remainingQuantity })
    }
    for (const [taskId, before] of puts) {
      if (next.has(taskId)) {
        continue
      }
      const task = await read(taskId)
      const seen = collect(task, before.seen)
      // 목록에 다 담기지 않았을 뿐인 작업은 계속 지켜본다
      if (OPEN.includes(task.status)) {
        next.set(taskId, { seen, remaining: task.remainingQuantity })
      }
    }
    const head = open[0]
    const waiting = head ? { ...putJob(await read(head.taskId)), quantity: head.remainingQuantity } : null
    puts = next
    started = true
    return { waiting, moves }
  }

  function putJob(task) {
    const { taskId, inboundOrderId, productName, lotNumber, expirationDate } = task
    return { role: 'putaway', taskId, orderId: inboundOrderId, product: productName, lotNumber, expirationDate }
  }

  // 앞 조회가 끝나지 않았으면 null. 실패한 쪽도 null이라 화면은 그대로 둔다
  async function poll() {
    if (busy) {
      return null
    }
    busy = true
    const [pick, putaway] = await Promise.allSettled([readPicks(), readPuts()])
    busy = false
    return { pick: pick.value ?? null, putaway: putaway.value ?? null }
  }

  return { poll }
}
