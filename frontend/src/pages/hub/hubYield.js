// 장비끼리 겹치지 않게 기다리거나 옆으로 비키는 판단
const GAP = 2.8
const AHEAD = 0.6
const SIDE = 1.6
const PASS_RANGE = 4
const SIDE_SPEED = 2.4
const YIELDING = new Set(['forklift', 'agv', 'worker', 'cart'])

// from이 진행 방향 앞쪽 가까이에 other를 두고 있는지 여부
function faces(from, other) {
  const x = other.x - from.x
  const z = other.z - from.z
  const distance = Math.hypot(x, z)
  return distance < GAP && x * from.dirX + z * from.dirZ > distance * AHEAD
}

// 앞에서 움직이는 장비는 기다린다. 마주 오는 장비는 서로 비켜 가므로 제외
export function isBlocked(vehicle, vehicles) {
  if (!vehicle.moving || !YIELDING.has(vehicle.kind)) {
    return false
  }
  return vehicles.some(
    (other) =>
      other !== vehicle &&
      other.moving &&
      YIELDING.has(other.kind) &&
      faces(vehicle, other) &&
      vehicle.dirX * other.dirX + vehicle.dirZ * other.dirZ > -0.5 &&
      !faces(other, vehicle),
  )
}

// 가까운 지게차가 있으면 진행 방향의 오른쪽으로 비킨 거리를 조금씩 바꾼다
export function sideStep(vehicle, vehicles, delta) {
  const near =
    vehicle.kind === 'forklift' &&
    vehicle.moving &&
    vehicles.some(
      (other) => other !== vehicle && other.kind === 'forklift' && Math.hypot(other.x - vehicle.x, other.z - vehicle.z) < PASS_RANGE,
    )
  const target = near ? SIDE : 0
  const current = vehicle.side ?? 0
  vehicle.side = current + Math.sign(target - current) * Math.min(Math.abs(target - current), SIDE_SPEED * delta)
  return { x: -vehicle.dirZ * vehicle.side, z: vehicle.dirX * vehicle.side }
}
