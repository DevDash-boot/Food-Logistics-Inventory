// 장비가 움직이는 기본 동작. yield마다 다음 프레임까지 기다린다
const CORNER_SPEED = 1.3
const BRAKE = 1.8

export const angleDiff = (to, from) => Math.atan2(Math.sin(to - from), Math.cos(to - from))

// 꺾이는 곳을 둥글린 경로를 잘게 나눈 점으로 만든다
export function roundPath(corners, radius = 1.7) {
  const points = []
  const push = (x, z, slow = false) => {
    const last = points.at(-1)
    if (!last || Math.hypot(last.x - x, last.z - z) > 0.01) {
      points.push({ x, z, slow, at: last ? last.at + Math.hypot(last.x - x, last.z - z) : 0 })
    }
  }
  corners.forEach(([x, z], index) => {
    const before = corners[index - 1]
    const after = corners[index + 1]
    if (!before || !after) {
      push(x, z)
      return
    }
    const inLength = Math.hypot(x - before[0], z - before[1])
    const outLength = Math.hypot(after[0] - x, after[1] - z)
    const cut = Math.min(radius, inLength / 2, outLength / 2)
    if (cut < 0.05) {
      push(x, z)
      return
    }
    const start = [x + ((before[0] - x) / inLength) * cut, z + ((before[1] - z) / inLength) * cut]
    const end = [x + ((after[0] - x) / outLength) * cut, z + ((after[1] - z) / outLength) * cut]
    for (let step = 0; step <= 12; step += 1) {
      const t = step / 12
      const keep = 1 - t
      push(
        keep * keep * start[0] + 2 * keep * t * x + t * t * end[0],
        keep * keep * start[1] + 2 * keep * t * z + t * t * end[1],
        true,
      )
    }
  })
  return points
}

function pointAt(path, distance) {
  let index = 1
  while (index < path.length - 1 && path[index].at < distance) {
    index += 1
  }
  const a = path[index - 1]
  const b = path[index]
  const t = Math.min(1, Math.max(0, (distance - a.at) / (b.at - a.at)))
  // 꺾이는 점에서 앞뒤 구간 방향을 이어 붙여 짐이 튀지 않게 한다
  const heading = Math.atan2(b.x - a.x, b.z - a.z)
  const near = t < 0.5 ? path[index - 2] : path[index + 1]
  const from = t < 0.5 ? a : b
  const other = near ? Math.atan2((near.x - from.x) * (t < 0.5 ? -1 : 1), (near.z - from.z) * (t < 0.5 ? -1 : 1)) : heading
  return {
    x: a.x + (b.x - a.x) * t,
    z: a.z + (b.z - a.z) * t,
    heading: heading + angleDiff(other, heading) * Math.abs(0.5 - t),
  }
}

// 모퉁이에 들어서기 전에 미리 줄이는 속도
function cornerLimit(path, distance) {
  const next = path.find((point) => point.slow && point.at >= distance - 0.2)
  return next ? Math.sqrt(CORNER_SPEED ** 2 + 2 * BRAKE * Math.max(0, next.at - distance)) : Infinity
}

export function* pause(seconds) {
  let left = seconds
  while (left > 0) {
    left -= yield
  }
}

export function* waitFor(test) {
  while (!test()) {
    yield
  }
}

export function* turnTo(vehicle, heading) {
  let rate = 0
  for (;;) {
    const left = angleDiff(heading, vehicle.heading)
    if (Math.abs(left) < 0.004) {
      vehicle.heading = heading
      return
    }
    const delta = yield
    rate = Math.min(1.25, rate + 2.2 * delta, Math.sqrt(2 * 2.2 * Math.abs(left)) + 0.05)
    vehicle.heading += Math.sign(left) * Math.min(Math.abs(left), rate * delta)
  }
}

export function* liftTo(vehicle, height) {
  while (Math.abs(height - vehicle.lift) > 0.001) {
    const delta = yield
    const left = height - vehicle.lift
    vehicle.lift += Math.sign(left) * Math.min(Math.abs(left), 1.1 * delta)
  }
  vehicle.lift = height
}

function* travel(vehicle, length, top, place, limit) {
  let done = 0
  let speed = 0
  vehicle.moving = true
  while (done < length) {
    const delta = yield
    speed = Math.min(top, speed + 2 * delta, Math.sqrt(2 * BRAKE * (length - done)) + 0.06, limit?.(done) ?? Infinity)
    done = Math.min(length, done + speed * delta)
    vehicle.speed = speed
    place(done)
  }
  vehicle.moving = false
  vehicle.speed = 0
}

// 앞을 보고 경로를 따라간다
export function* drive(vehicle, corners, top = 3) {
  const path = roundPath([[vehicle.x, vehicle.z], ...corners])
  if (path.length < 2) {
    return
  }
  yield* turnTo(vehicle, pointAt(path, 0).heading)
  const follow = (done) => {
    const pose = pointAt(path, done)
    vehicle.x = pose.x
    vehicle.z = pose.z
    vehicle.heading = pose.heading
  }
  yield* travel(vehicle, path.at(-1).at, top, follow, (done) => cornerLimit(path, done))
}

// 방향은 그대로 두고 z로만 전진하거나 후진한다
export function* shift(vehicle, z, top = 1.1) {
  const from = vehicle.z
  yield* travel(vehicle, Math.abs(z - from), top, (done) => {
    vehicle.z = from + Math.sign(z - from) * done
  })
}

export function* slideTo(vehicle, target) {
  while (Math.abs(target - vehicle.slide) > 0.001) {
    const delta = yield
    const left = target - vehicle.slide
    vehicle.slide += Math.sign(left) * Math.min(Math.abs(left), 1.1 * delta)
  }
  vehicle.slide = target
}

// 방향을 바꾸지 않고 곧은 선으로 미끄러지듯 옮긴다
export function* glide(vehicle, x, z, top = 1.5) {
  const from = { x: vehicle.x, z: vehicle.z }
  const length = Math.hypot(x - from.x, z - from.z)
  yield* travel(vehicle, length, top, (done) => {
    vehicle.x = from.x + ((x - from.x) * done) / length
    vehicle.z = from.z + ((z - from.z) * done) / length
  })
}
