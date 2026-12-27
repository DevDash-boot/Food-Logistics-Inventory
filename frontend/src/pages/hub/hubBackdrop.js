// 움직이지 않는 창고를 한 장으로 그려 두고 카메라가 움직일 때만 다시 그린다
import * as THREE from 'three'

// 배경에만 속하는 물체의 층. 움직이는 물체는 기본 층 0에 남는다
const STILL = 1
// 느린 기기에서 카메라를 돌리는 동안 쓰는 배경 해상도
const ROUGH = 0.75
const SETTLE_MS = 160
// 화면에서 한 픽셀도 안 되는 카메라 흔들림은 멈춘 것으로 본다
const STEADY = { turn: 1e-4, shift: 0.01, lens: 1e-4 }

function sameView(a, b) {
  return a.elements.every((value, index) => Math.abs(value - b.elements[index]) < (index < 12 ? STEADY.turn : STEADY.shift))
}

function sameLens(a, b) {
  return a.elements.every((value, index) => Math.abs(value - b.elements[index]) < STEADY.lens)
}

// 그래픽카드 없이 CPU로 3D를 그리는 브라우저인지 확인한다
export function drawsOnCpu() {
  const context = document.createElement('canvas').getContext('webgl2')
  const info = context?.getExtension('WEBGL_debug_renderer_info')
  const name = info ? context.getParameter(info.UNMASKED_RENDERER_WEBGL) : ''
  context?.getExtension('WEBGL_lose_context')?.loseContext()
  return /swiftshader|basic render|llvmpipe|warp/i.test(name)
}

// userData.moving이 붙은 것과 유리벽을 빼고 배경 층으로 옮긴다
export function markStill(scene) {
  scene.traverse((item) => {
    if (item.isLight) {
      item.layers.enable(STILL)
    } else if (!item.userData.moving) {
      item.layers.set(STILL)
    }
  })
}

// 움직이던 물체가 멈추면 배경 층으로, 다시 움직이면 원래 층으로 옮긴다
export function setStill(object, still) {
  object.traverse((item) => item.layers.set(still ? STILL : 0))
}

// lite면 움직이는 물체의 반사광을 빼고 그만큼 주변 빛을 올린다
export function createBackdrop(renderer, scene, camera, { lite, ambient }) {
  const makeTarget = (samples) => {
    const target = new THREE.WebGLRenderTarget(1, 1, { samples, type: THREE.HalfFloatType })
    target.depthTexture = new THREE.DepthTexture(1, 1)
    return target
  }
  // 두 배로 크게 그린 뒤 줄여 글자와 가장자리를 또렷하게 한다
  const fine = makeTarget(2)
  const rough = makeTarget(lite ? 0 : 4)
  // 화면 크기로 줄인 완성본. 매번 이 그림만 옮긴다
  const flat = new THREE.WebGLRenderTarget(1, 1, { depthBuffer: false, minFilter: THREE.NearestFilter, magFilter: THREE.NearestFilter })

  const vertexShader = 'varying vec2 vUv; void main() { vUv = uv; gl_Position = vec4(position.xy, 0.0, 1.0); }'
  const shrink = new THREE.ShaderMaterial({
    uniforms: { source: { value: null } },
    vertexShader,
    fragmentShader: `
      uniform sampler2D source;
      varying vec2 vUv;
      #include <tonemapping_pars_fragment>
      void main() {
        gl_FragColor = sRGBTransferOETF(vec4(NeutralToneMapping(texture2D(source, vUv).rgb), 1.0));
      }`,
    depthTest: false,
    depthWrite: false,
  })
  // 그려 둔 색과 깊이를 화면에 옮겨 장비가 랙 뒤로 가려지게 한다
  const look = new THREE.ShaderMaterial({
    uniforms: { still: { value: flat.texture }, depth: { value: null } },
    vertexShader,
    fragmentShader: `
      uniform sampler2D still;
      uniform highp sampler2D depth;
      varying vec2 vUv;
      void main() {
        gl_FragColor = vec4(texture2D(still, vUv).rgb, 1.0);
        gl_FragDepth = texture2D(depth, vUv).r;
      }`,
    depthFunc: THREE.AlwaysDepth,
  })
  const quad = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), look)
  quad.frustumCulled = false
  const quadScene = new THREE.Scene()
  quadScene.add(quad)
  const quadCamera = new THREE.Camera()

  const { background, environment } = scene
  const glow = ambient.intensity
  const seen = { view: new THREE.Matrix4(), lens: new THREE.Matrix4() }
  let stale = true
  let shown = fine
  let movedAt = 0

  function paint(target) {
    camera.layers.set(STILL)
    scene.background = background
    scene.environment = environment
    ambient.intensity = glow
    renderer.setRenderTarget(target)
    renderer.clear()
    renderer.render(scene, camera)
    quad.material = shrink
    shrink.uniforms.source.value = target.texture
    renderer.setRenderTarget(flat)
    renderer.render(quadScene, quadCamera)
    renderer.setRenderTarget(null)
    quad.material = look
    look.uniforms.depth.value = target.depthTexture
    shown = target
  }

  function render(now, slow) {
    const moved = !sameView(seen.view, camera.matrixWorldInverse) || !sameLens(seen.lens, camera.projectionMatrix)
    if (moved) {
      seen.view.copy(camera.matrixWorldInverse)
      seen.lens.copy(camera.projectionMatrix)
      movedAt = now
    }
    if (stale) {
      stale = false
      paint(fine)
    } else if (moved) {
      paint(slow ? rough : fine)
    } else if (shown === rough && now - movedAt > SETTLE_MS) {
      paint(fine)
    }
    renderer.render(quadScene, quadCamera)
    camera.layers.set(0)
    scene.background = null
    if (lite) {
      scene.environment = null
      ambient.intensity = glow * 1.7
    }
    renderer.render(scene, camera)
  }

  function resize() {
    const { x, y } = renderer.getDrawingBufferSize(new THREE.Vector2())
    // 고해상도 화면은 이미 촘촘해서 그대로 그린다
    const dense = renderer.getPixelRatio() > 1.25 ? 1 : 2
    fine.samples = dense === 1 ? 4 : 2
    fine.setSize(x * dense, y * dense)
    rough.setSize(Math.ceil(x * ROUGH), Math.ceil(y * ROUGH))
    flat.setSize(x, y)
    stale = true
  }

  // 배경에 있는 물체가 바뀌어 다시 그려야 할 때 부른다
  function refresh() {
    stale = true
  }

  function dispose() {
    ;[fine, rough].forEach((target) => {
      target.depthTexture.dispose()
      target.dispose()
    })
    flat.dispose()
    quad.geometry.dispose()
    shrink.dispose()
    look.dispose()
  }

  return { render, resize, refresh, dispose, isMoving: (now) => now - movedAt < 400 }
}
