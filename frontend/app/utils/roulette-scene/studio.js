import * as THREE from "./vendor/three.module.min.js";

export { THREE };
export const TAU = Math.PI * 2;
export const clamp = (value) => Math.min(1, Math.max(0, value));
export const mix = (from, to, progress) => from + (to - from) * progress;
export const smooth = (value) => {
    const t = clamp(value);
    return t * t * (3 - 2 * t);
};
export const outCubic = (value) => 1 - (1 - clamp(value)) ** 3;
export const wrap = (angle) => ((angle % TAU) + TAU) % TAU;
export const nearAngle = (angle, reference) => reference + wrap(angle - reference + Math.PI) - Math.PI;

export function seededRandom(seed) {
    return () => {
        seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
        return seed / 4294967296;
    };
}

export function paintTexture(width, height, paint) {
    const canvas = document.createElement("canvas");
    canvas.width = width;
    canvas.height = height;
    paint(canvas.getContext("2d"), width, height);
    const texture = new THREE.CanvasTexture(canvas);
    texture.colorSpace = THREE.SRGBColorSpace;
    texture.anisotropy = 4;
    return texture;
}

export function environment() {
    const texture = paintTexture(512, 256, (ctx, width, height) => {
        const base = ctx.createLinearGradient(0, 0, 0, height);
        base.addColorStop(0, "#25474c");
        base.addColorStop(.52, "#141c18");
        base.addColorStop(1, "#4e3825");
        ctx.fillStyle = base;
        ctx.fillRect(0, 0, width, height);
        for (const [x, y, radius, color] of [
            [80, 57, 91, "#fff0ce"], [350, 73, 82, "#7affd8"], [234, 48, 65, "#f5b063"],
            [460, 162, 63, "#c8ebf3"],
        ]) {
            const light = ctx.createRadialGradient(x, y, 4, x, y, radius);
            light.addColorStop(0, color);
            light.addColorStop(1, "#0000");
            ctx.fillStyle = light;
            ctx.fillRect(0, 0, width, height);
        }
    });
    texture.mapping = THREE.EquirectangularReflectionMapping;
    return texture;
}

export function grainTexture(base, seed, wood = false) {
    const texture = paintTexture(512, 256, (ctx, width, height) => {
        const random = seededRandom(seed);
        ctx.fillStyle = base;
        ctx.fillRect(0, 0, width, height);
        if (wood) {
            for (let row = -30; row < height + 24; row += .75) {
                ctx.strokeStyle = random() > .52 ? "#130802" : "#ffd19a";
                ctx.globalAlpha = .02 + random() * .22;
                ctx.lineWidth = .4 + random() * 1.15;
                ctx.beginPath();
                ctx.moveTo(-2, row);
                for (let x = 0; x <= width; x += 6) {
                    const wave = 7 * Math.sin(x / 60 + row / 45) + 3 * Math.sin(x / 23 + row / 16);
                    ctx.lineTo(x, row + wave);
                }
                ctx.stroke();
            }
        }
        for (let i = 0; i < 14500; i += 1) {
            ctx.globalAlpha = random() * (wood ? .17 : .21);
            ctx.fillStyle = i % 2 ? "#ffffff" : "#000000";
            ctx.fillRect(random() * width, random() * height, wood ? 2 : 1, 1);
        }
    });
    texture.wrapS = texture.wrapT = THREE.RepeatWrapping;
    return texture;
}

export function standard(color, metalness = 0, roughness = .5, extras = {}) {
    return new THREE.MeshStandardMaterial({ color, metalness, roughness, ...extras });
}

export function mesh(parent, geometry, material, position = [0, 0, 0]) {
    const object = new THREE.Mesh(geometry, material);
    object.position.set(...position);
    parent.add(object);
    return object;
}

function rectangle(path, width, height, radius, x = 0, y = 0) {
    const left = x - width / 2;
    const bottom = y - height / 2;
    const right = x + width / 2;
    const top = y + height / 2;
    path.moveTo(left + radius, bottom);
    path.lineTo(right - radius, bottom);
    path.quadraticCurveTo(right, bottom, right, bottom + radius);
    path.lineTo(right, top - radius);
    path.quadraticCurveTo(right, top, right - radius, top);
    path.lineTo(left + radius, top);
    path.quadraticCurveTo(left, top, left, top - radius);
    path.lineTo(left, bottom + radius);
    path.quadraticCurveTo(left, bottom, left + radius, bottom);
    return path;
}

export function plate(width, height, depth, radius, holes = []) {
    const shape = rectangle(new THREE.Shape(), width, height, radius);
    for (const [w, h, r, x, y] of holes) {
        shape.holes.push(rectangle(new THREE.Path(), w, h, r, x, y));
    }
    const bevel = Math.min(.09, depth * .23, radius / 2);
    const geometry = new THREE.ExtrudeGeometry(shape, {
        depth, bevelEnabled: true, bevelSize: bevel, bevelThickness: bevel, bevelSegments: 3, steps: 1,
        curveSegments: 9,
    });
    return geometry.translate(0, 0, -depth / 2);
}

export function lathe(parent, profile, material) {
    return mesh(parent, new THREE.LatheGeometry(profile.map(([r, y]) => new THREE.Vector2(r, y)), 100), material);
}

export function band(parent, radius, tube, y, material) {
    const ring = mesh(parent, new THREE.TorusGeometry(radius, tube, 10, 112), material, [0, y, 0]);
    ring.rotation.x = Math.PI / 2;
    return ring;
}

export function polar(target, angle, radius, y) {
    return target.set(Math.cos(angle) * radius, y, Math.sin(angle) * radius);
}

export function makeStudio({ position, target, fov, background, sideLights }) {
    const scene = new THREE.Scene();
    scene.background = paintTexture(512, 384, (ctx, width, height) => {
        const backdrop = ctx.createRadialGradient(width * .46, height * .38, 12, width * .46, height * .38, width * .65);
        backdrop.addColorStop(0, "#204b38");
        backdrop.addColorStop(.58, "#142d23");
        backdrop.addColorStop(1, background);
        ctx.fillStyle = backdrop;
        ctx.fillRect(0, 0, width, height);
    });
    scene.environment = environment();
    scene.environmentIntensity = .94;
    const camera = new THREE.PerspectiveCamera(fov, 1, .1, 35);
    const origin = new THREE.Vector3(...position);
    const look = new THREE.Vector3(...target);

    function aim(x = 0, y = 0, push = 0) {
        camera.position.copy(origin).lerp(look, push);
        camera.position.x += x;
        camera.position.y += y;
        camera.lookAt(look);
    }
    aim();
    scene.add(new THREE.HemisphereLight("#ffebce", "#274236", 1.65));
    const key = new THREE.DirectionalLight("#ffe0ae", 3.15);
    key.position.set(-4, 8, 6);
    scene.add(key);
    for (const [color, intensity, x, y, z] of sideLights) {
        const light = new THREE.PointLight(color, intensity, 16, 2);
        light.position.set(x, y, z);
        scene.add(light);
    }
    return { scene, camera, aim };
}

export function makeBurst(scene, { seed, count, coins = 0, spread = 1, size = .19 }) {
    const random = seededRandom(seed);
    const colors = ["#fff4bf", "#ffcb5b", "#f28534", "#91ffcd"];
    const lightTexture = paintTexture(64, 64, (ctx) => {
        const glow = ctx.createRadialGradient(32, 32, 0, 32, 32, 31);
        glow.addColorStop(0, "#ffffff");
        glow.addColorStop(.24, "#fffce8");
        glow.addColorStop(1, "#ffffff00");
        ctx.fillStyle = glow;
        ctx.fillRect(0, 0, 64, 64);
    });
    const positions = new Float32Array(count * 3);
    const vertexColors = new Float32Array(count * 3);
    const trajectories = Array.from({ length: count + coins }, (_, index) => {
        const angle = random() * TAU;
        const speed = (.65 + random() * 3.1) * spread;
        if (index < count) {
            new THREE.Color(colors[index % colors.length]).toArray(vertexColors, index * 3);
        }
        return { x: Math.cos(angle) * speed, y: .9 + random() * 2.8, z: Math.sin(angle) * speed, spin: random() * 11 };
    });
    const geometry = new THREE.BufferGeometry();
    geometry.setAttribute("position", new THREE.BufferAttribute(positions, 3));
    geometry.setAttribute("color", new THREE.BufferAttribute(vertexColors, 3));
    const sparks = new THREE.Points(geometry, new THREE.PointsMaterial({
        size, map: lightTexture, transparent: true, depthWrite: false, vertexColors: true, blending: THREE.AdditiveBlending,
    }));
    sparks.frustumCulled = false;
    scene.add(sparks);
    let cascade;
    if (coins > 0) {
        cascade = new THREE.InstancedMesh(
            new THREE.CylinderGeometry(.104, .104, .034, 12),
            standard("#efb04d", .87, .23),
            coins,
        );
        cascade.frustumCulled = false;
        scene.add(cascade);
    }
    const dummy = new THREE.Object3D();

    return function burst(elapsed, origin) {
        const visible = elapsed >= 0 && elapsed < 1.8;
        sparks.visible = visible;
        if (cascade) cascade.visible = visible;
        if (!visible) return;
        sparks.material.opacity = .96 * (1 - clamp(elapsed / 1.8));
        for (let index = 0; index < trajectories.length; index += 1) {
            const velocity = trajectories[index];
            const x = origin.x + elapsed * velocity.x;
            const y = origin.y + elapsed * velocity.y - 2.35 * elapsed ** 2;
            const z = origin.z + elapsed * velocity.z;
            if (index < count) {
                positions.set([x, y, z], index * 3);
            } else {
                dummy.position.set(x, y, z);
                dummy.rotation.set(velocity.spin * elapsed, elapsed * 4, elapsed * 8 + index);
                dummy.scale.setScalar(1 - smooth((elapsed - 1.2) / .6));
                dummy.updateMatrix();
                cascade.setMatrixAt(index - count, dummy.matrix);
            }
        }
        geometry.attributes.position.needsUpdate = true;
        if (cascade) cascade.instanceMatrix.needsUpdate = true;
    };
}

export function disposeScene(scene) {
    const geometries = new Set();
    const materials = new Set();
    const textures = new Set([scene.environment, scene.background]);
    scene.traverse((object) => {
        if (object.geometry) geometries.add(object.geometry);
        if (object.material) {
            for (const material of Array.isArray(object.material) ? object.material : [object.material]) {
                materials.add(material);
            }
        }
        if (object.isInstancedMesh) object.dispose();
    });
    for (const material of materials) {
        for (const value of Object.values(material)) {
            if (value?.isTexture) textures.add(value);
        }
        material.dispose();
    }
    for (const geometry of geometries) geometry.dispose();
    for (const texture of textures) texture?.dispose();
}
