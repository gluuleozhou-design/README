import { useEffect, useRef } from 'react';
import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import { useSetting } from '../lib/store';

/** Outlines (radius, height) turned around the piece's axis. */
const OUTLINE: Record<string, [number, number][]> = {
  p: [[0, 0], [0.62, 0], [0.64, 0.12], [0.5, 0.24], [0.42, 0.34], [0.26, 0.55], [0.2, 1.0], [0.36, 1.08], [0.36, 1.16], [0.2, 1.22], [0.3, 1.34], [0.34, 1.5], [0.29, 1.68], [0.14, 1.8], [0, 1.83]],
  r: [[0, 0], [0.72, 0], [0.74, 0.16], [0.58, 0.3], [0.5, 0.42], [0.36, 0.72], [0.33, 1.35], [0.48, 1.46], [0.52, 1.56], [0.52, 1.84], [0.36, 1.84], [0.34, 1.7], [0, 1.7]],
  b: [[0, 0], [0.68, 0], [0.7, 0.14], [0.54, 0.28], [0.46, 0.4], [0.28, 0.7], [0.2, 1.36], [0.4, 1.44], [0.4, 1.52], [0.22, 1.6], [0.34, 1.82], [0.33, 2.05], [0.14, 2.36], [0.08, 2.42], [0.1, 2.5], [0, 2.56]],
  k: [[0, 0], [0.86, 0], [0.88, 0.16], [0.72, 0.3], [0.62, 0.42], [0.5, 0.56], [0.34, 0.95], [0.26, 1.75], [0.5, 1.84], [0.52, 1.93], [0.34, 2.0], [0.42, 2.06], [0.42, 2.13], [0.3, 2.2], [0.44, 2.7], [0.5, 2.92], [0.2, 3.06], [0.14, 3.14], [0, 3.14]],
};

/** Smooth around the axis, crisp along the profile, like a turned piece. */
const turned = (outline: [number, number][]) => outline.slice(1).map(([r1, y1], i) => {
  const [r0, y0] = outline[i];
  const h = y1 - y0 || 1e-4;
  return new THREE.CylinderGeometry(r1, r0, Math.abs(h), 48, 1, true).translate(0, (y0 + y1) / 2, 0);
});
const cut = (g: THREE.BufferGeometry) => { const f = g.index ? g.toNonIndexed() : g; f.computeVertexNormals(); return f; };
const merge = (parts: THREE.BufferGeometry[]) => mergeGeometries(parts.map((g) => (g.index ? g.toNonIndexed() : g)))!;

function pieceGeometry(kind: string): THREE.BufferGeometry {
  if (kind === 'n') {
    const s = new THREE.Shape();
    const pts: [number, number][] = [[-0.42, 0.42], [-0.44, 0.75], [-0.3, 1.1], [-0.42, 1.4], [-0.36, 1.78], [-0.12, 2.08], [-0.06, 2.28], [0.06, 2.1], [0.3, 1.98], [0.44, 1.78], [0.74, 1.5], [0.7, 1.32], [0.54, 1.28], [0.36, 1.4], [0.18, 1.36], [0.34, 1.1], [0.42, 0.78], [0.4, 0.42]];
    pts.forEach(([x, y], i) => (i ? s.lineTo(x, y) : s.moveTo(x, y)));
    const head = new THREE.ExtrudeGeometry(s, { depth: 0.24, bevelEnabled: true, bevelThickness: 0.14, bevelSize: 0.1, bevelSegments: 2 });
    head.translate(0, 0, -0.12);
    return merge([cut(head), ...turned([[0, 0], [0.7, 0], [0.72, 0.15], [0.56, 0.29], [0.52, 0.4], [0.44, 0.46], [0, 0.46]])]);
  }
  const parts: THREE.BufferGeometry[] = turned(OUTLINE[kind]);
  if (kind === 'k') {
    // The crown is a faceted cup, as in the brand artwork.
    parts.push(cut(new THREE.CylinderGeometry(0.62, 0.33, 0.8, 8).translate(0, 2.6, 0)), cut(new THREE.CylinderGeometry(0.16, 0.6, 0.2, 8).translate(0, 3.09, 0)));
    parts.push(new THREE.BoxGeometry(0.17, 0.62, 0.15).translate(0, 3.46, 0), new THREE.BoxGeometry(0.5, 0.17, 0.15).translate(0, 3.5, 0));
  }
  if (kind === 'r') for (let i = 0; i < 6; i++) parts.push(new THREE.BoxGeometry(0.2, 0.2, 0.16).translate(0, 1.92, 0.44).rotateY((i * Math.PI) / 3));
  return merge(parts);
}

interface Body { obj: THREE.Object3D; spin: THREE.Vector3; fall: number; sway: number; phase: number; home: THREE.Vector3; hero: boolean }

/** Dark set of drifting chess pieces behind the home screen. Decorative: hidden from assistive tech. */
export default function HeroScene() {
  const host = useRef<HTMLDivElement>(null);
  const on = useSetting('background3d');
  useEffect(() => {
    const el = host.current;
    if (!el || !on) return;
    let renderer: THREE.WebGLRenderer;
    try { renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: 'low-power' }); } catch { return; }
    renderer.setPixelRatio(Math.min(devicePixelRatio, 1.5));
    renderer.toneMapping = THREE.NeutralToneMapping;
    renderer.toneMappingExposure = 1;
    el.appendChild(renderer.domElement);
    const scene = new THREE.Scene();
    scene.background = new THREE.Color('#04070f');
    scene.fog = new THREE.Fog('#04070f', 9, 27);
    const camera = new THREE.PerspectiveCamera(34, 1, 0.1, 60);
    camera.position.set(0, 1.5, 13);
    camera.lookAt(0, 1.4, 0);

    scene.add(new THREE.AmbientLight('#7f9bd0', 0.42));
    const key = new THREE.DirectionalLight('#d6e4ff', 2.3);
    key.position.set(-5, 5, 6);
    const rim = new THREE.DirectionalLight('#a4c2ff', 2.6);
    rim.position.set(7, 3, -5);
    const glow = new THREE.PointLight('#8cb6ff', 40, 18, 2);
    glow.position.set(4.5, -1.6, -1);
    scene.add(key, rim, glow);

    const stone = new THREE.MeshStandardMaterial({ color: '#43597f', roughness: 0.5, metalness: 0.15 });
    const heroMat = new THREE.MeshStandardMaterial({ color: '#5c7fc0', roughness: 0.38, metalness: 0.15 });
    const dim = new THREE.MeshStandardMaterial({ color: '#26334d', roughness: 0.65, metalness: 0.1 });
    const cache = new Map<string, THREE.BufferGeometry>();
    const make = (kind: string, mat: THREE.Material, scale: number) => {
      const geo = cache.get(kind) ?? cache.set(kind, pieceGeometry(kind)).get(kind)!;
      const inner = new THREE.Group();
      inner.add(new THREE.Mesh(geo, mat));
      inner.position.y = kind === 'k' ? -1.7 : -1;
      const g = new THREE.Group();
      g.add(inner);
      g.scale.setScalar(scale);
      return g;
    };

    // Seeded, so the arrangement is composed rather than different on each visit.
    let seed = 11;
    const rnd = (a: number, b: number) => a + ((seed = (seed * 16807) % 2147483647) / 2147483647) * (b - a);
    const bodies: Body[] = [];
    const put = (obj: THREE.Object3D, x: number, y: number, z: number, rot: [number, number, number], hero = false, fall = rnd(0.1, 0.24)) => {
      obj.position.set(x, y, z);
      obj.rotation.set(...rot);
      scene.add(obj);
      bodies.push({ obj, spin: new THREE.Vector3(rnd(-0.1, 0.1), rnd(-0.14, 0.14), rnd(-0.08, 0.08)), fall, sway: rnd(0.05, 0.2), phase: rnd(0, 6), home: new THREE.Vector3(x, y, z), hero });
    };
    put(make('k', heroMat, 1.3), 2.6, 2.5, 0.2, [0.12, 0.5, -0.32], true, 0);
    put(make('n', stone, 1.1), -5.1, 3.75, -1.6, [0.1, -0.35, 0.28]);
    put(make('r', stone, 0.98), 6.1, 3.3, -1.6, [0.2, 0.4, -0.38]);
    put(make('r', stone, 0.8), 6.2, 0.7, -0.8, [0.1, 0.8, -0.3]);
    put(make('p', stone, 0.66), 4.9, 1.9, -3, [0.2, 0.2, 0.2]);
    put(make('n', stone, 0.8), -0.6, -0.75, 0, [0.1, 0.5, -0.55]);
    put(make('p', stone, 0.66), -2.5, -0.95, -0.4, [0.1, 0, 0.2]);
    put(make('b', stone, 0.8), -6.6, 0.5, -2.4, [0.2, 0.2, 0.5]);
    for (let i = 0; i < 9; i++) put(make('prbnpp'[i % 6], dim, rnd(0.5, 0.8)), rnd(-9, 9), rnd(-2, 8), rnd(-12, -5), [rnd(-1, 1), rnd(-3, 3), rnd(-1, 1)]);
    const shard = cut(new THREE.TetrahedronGeometry(0.2));
    const block = new THREE.BoxGeometry(0.5, 0.8, 0.45);
    for (let i = 0; i < 30; i++) {
      const m = new THREE.Mesh(shard, i % 3 ? stone : heroMat);
      m.scale.set(rnd(0.4, 1.2), rnd(0.6, 1.8), rnd(0.3, 0.8));
      put(m, rnd(-7.5, 8), rnd(-2, 7), rnd(-5, 2), [rnd(0, 3), rnd(0, 3), rnd(0, 3)], false, rnd(0.12, 0.35));
    }
    for (const [x, y, z, s] of [[-5.6, -1.7, 0.6, 1.8], [4.4, -1.4, 0.4, 1.3], [2.6, -1.9, 0.8, 0.8], [5.9, -1.9, -1.2, 1.1], [-3.7, -2.1, -0.4, 0.8]]) {
      const m = new THREE.Mesh(block, dim);
      m.scale.setScalar(s);
      put(m, x, y, z, [rnd(0, 1), rnd(0, 3), rnd(0.3, 1)], true, 0);
    }

    // Floor: a checkerboard running to a lit horizon.
    const c = document.createElement('canvas');
    c.width = c.height = 128;
    const g = c.getContext('2d')!;
    g.fillStyle = '#070d1b'; g.fillRect(0, 0, 128, 128);
    g.fillStyle = '#3f6fc4'; g.fillRect(0, 0, 64, 64); g.fillRect(64, 64, 64, 64);
    const tex = new THREE.CanvasTexture(c);
    tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
    tex.repeat.set(12, 12);
    tex.anisotropy = 8;
    tex.colorSpace = THREE.SRGBColorSpace;
    const floor = new THREE.Mesh(new THREE.PlaneGeometry(60, 60), new THREE.MeshStandardMaterial({ map: tex, roughness: 0.35, metalness: 0.5 }));
    floor.rotation.set(-Math.PI / 2, 0, 0.42);
    floor.position.y = -2.9;
    floor.renderOrder = -2;
    scene.add(floor);
    const gc = document.createElement('canvas');
    gc.width = gc.height = 128;
    const gg = gc.getContext('2d')!;
    const rg = gg.createRadialGradient(64, 64, 0, 64, 64, 64);
    rg.addColorStop(0, 'rgba(90,150,255,.8)'); rg.addColorStop(0.35, 'rgba(50,100,220,.28)'); rg.addColorStop(1, 'rgba(20,40,120,0)');
    gg.fillStyle = rg; gg.fillRect(0, 0, 128, 128);
    const haloTex = new THREE.CanvasTexture(gc);
    const halo = (x: number, y: number, z: number, w: number, h: number, o: number) => {
      const s = new THREE.Sprite(new THREE.SpriteMaterial({ map: haloTex, blending: THREE.AdditiveBlending, depthWrite: false, opacity: o, fog: false, toneMapped: false, depthTest: false }));
      // Drawn after the floor and before the pieces, so it lights the horizon without veiling them.
      s.material.transparent = false; s.renderOrder = -1;
      s.position.set(x, y, z); s.scale.set(w, h, 1); scene.add(s);
    };
    halo(8, -2.9, -15, 44, 9, 0.5);
    halo(4.2, -2.6, -6, 13, 2.6, 0.5);
    halo(3, 2.2, -5, 11, 12, 0.2);

    const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
    const size = () => {
      const { clientWidth: w, clientHeight: h } = el;
      if (!w || !h) return;
      renderer.setSize(w, h);
      camera.aspect = w / h;
      // Keep the composition's width in view on narrower windows.
      camera.fov = camera.aspect < 1.5 ? 34 * Math.min(1.7, 1.5 / camera.aspect) : 34;
      camera.updateProjectionMatrix();
      if (still) renderer.render(scene, camera);
    };
    const ro = new ResizeObserver(size);
    ro.observe(el);
    size();

    let raf = 0;
    let prev = performance.now();
    let acc = 0;
    let time = 0;
    let visible = true;
    const io = new IntersectionObserver(([e]) => { visible = e.isIntersecting; });
    io.observe(el);
    const frame = (now: number) => {
      raf = requestAnimationFrame(frame);
      const dt = Math.min(0.1, (now - prev) / 1000);
      prev = now;
      if (!visible || document.hidden) return;
      // Thirty frames a second is plenty for a slow drift and halves the GPU work.
      if ((acc += dt) < 1 / 31) return;
      time += acc;
      for (const b of bodies) {
        b.obj.rotation.x += b.spin.x * acc * (b.hero ? 0.12 : 1);
        b.obj.rotation.y += b.spin.y * acc * (b.hero ? 0.5 : 1);
        b.obj.rotation.z += b.spin.z * acc * (b.hero ? 0 : 1);
        b.obj.position.y = b.hero ? b.home.y + Math.sin(time * 0.4 + b.phase) * 0.09 : b.obj.position.y - b.fall * acc;
        b.obj.position.x = b.home.x + Math.sin(time * 0.25 + b.phase) * b.sway;
        if (b.obj.position.y < -4.5) b.obj.position.y = 8.5;
      }
      acc = 0;
      renderer.render(scene, camera);
    };
    if (still) renderer.render(scene, camera);
    else raf = requestAnimationFrame(frame);
    return () => {
      cancelAnimationFrame(raf);
      ro.disconnect();
      io.disconnect();
      scene.traverse((o) => { if (o instanceof THREE.Mesh) o.geometry.dispose(); });
      [stone, heroMat, dim].forEach((m) => m.dispose());
      [tex, haloTex].forEach((t) => t.dispose());
      renderer.dispose();
      renderer.domElement.remove();
    };
  }, [on]);
  return <div className="hero-scene" ref={host} aria-hidden />;
}
