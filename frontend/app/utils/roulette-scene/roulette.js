import {
    THREE, TAU, band, clamp, grainTexture, lathe, makeBurst, makeStudio, mesh, mix, nearAngle,
    outCubic, paintTexture, plate, polar, smooth, standard, wrap,
} from "./studio.js";

const ZERO_ANGLE = -Math.PI / 2;
const VIEW_ANGLE = Math.PI * .44;

function wedge(inner, outer, start, end, y) {
    const vertices = [];
    for (let section = 0; section < 5; section += 1) {
        const a = mix(start, end, section / 5);
        const b = mix(start, end, (section + 1) / 5);
        const xy = (r, angle) => [r * Math.cos(angle), y, r * Math.sin(angle)];
        vertices.push(...xy(inner, a), ...xy(outer, b), ...xy(outer, a));
        vertices.push(...xy(inner, a), ...xy(inner, b), ...xy(outer, b));
    }
    const geometry = new THREE.BufferGeometry();
    geometry.setAttribute("position", new THREE.Float32BufferAttribute(vertices, 3));
    geometry.computeVertexNormals();
    return geometry;
}

function numbersTexture(order, reds) {
    return paintTexture(1536, 1536, (ctx, width) => {
        const radius = width / 2;
        const arc = TAU / order.length;
        const inner = radius * .816;
        const outer = radius * .991;
        ctx.translate(radius, radius);
        for (let index = 0; index < order.length; index += 1) {
            const number = order[index];
            const angle = ZERO_ANGLE + index * arc;
            ctx.fillStyle = number === 0 ? "#0e8256" : reds.has(number) ? "#b82128" : "#121317";
            ctx.beginPath();
            ctx.arc(0, 0, outer, angle - arc / 2, angle + arc / 2);
            ctx.arc(0, 0, inner, angle + arc / 2, angle - arc / 2, true);
            ctx.closePath();
            ctx.fill();
            ctx.strokeStyle = "#b99764";
            ctx.lineWidth = 3;
            ctx.stroke();
            ctx.save();
            const r = (outer + inner) / 2;
            ctx.translate(Math.cos(angle) * r, Math.sin(angle) * r);
            ctx.rotate(angle + Math.PI / 2);
            ctx.font = "700 50px Georgia, serif";
            ctx.fillStyle = "#fff8d9";
            ctx.textAlign = "center";
            ctx.textBaseline = "middle";
            ctx.fillText(number, 0, 1);
            ctx.restore();
        }
    });
}

function chipStack(scene, x, z, height, color, angle, brass) {
    const body = standard(color, .17, .37);
    const ivory = standard("#e9dfc2", .1, .34);
    const chip = new THREE.CylinderGeometry(.195, .195, .054, 28);
    const inlay = new THREE.CylinderGeometry(.143, .143, .006, 26);
    for (let i = 0; i < height; i += 1) {
        const y = .044 + i * .058;
        mesh(scene, chip, i % 3 === 1 ? ivory : body, [x, y, z]);
    }
    const y = .045 + (height - 1) * .058;
    mesh(scene, inlay, ivory, [x, y + .028, z]);
    mesh(scene, new THREE.CylinderGeometry(.101, .101, .008, 26), body, [x, y + .032, z]);
    const mark = mesh(scene, new THREE.BoxGeometry(.074, .008, .016), brass, [x, y + .037, z]);
    mark.rotation.y = angle;
}

export function build(initial) {
    const order = initial.order;
    const reds = new Set(initial.red);
    const arc = TAU / order.length;
    const angleOf = (number) => ZERO_ANGLE + order.indexOf(number) * arc;
    const restingYaw = (number) => number === null ? 0 : wrap(angleOf(number) - VIEW_ANGLE);
    const { scene, camera, aim } = makeStudio({
        position: [2.50, 7.65, 6.85], target: [0, .48, 0], fov: 36,
        background: "#071813", sideLights: [["#78ffcd", 55, 5, 3, -4], ["#f5a352", 27, -5, 2, 1]],
    });

    const brass = standard("#d6a25f", .84, .25);
    const bright = standard("#f2c689", .85, .17);
    const darkBrass = standard("#79603d", .74, .36);
    const velvet = grainTexture("#113e30", 36);
    velvet.repeat.set(3, 3);
    const felt = standard("#e0e6dc", .0, .94, { map: velvet });
    const darkWood = new THREE.MeshPhysicalMaterial({
        color: "#b2764b", map: grainTexture("#623118", 59, true), roughness: .34,
        clearcoat: .54, clearcoatRoughness: .27,
    });
    const wood = new THREE.MeshPhysicalMaterial({
        color: "#d6a476", map: grainTexture("#70432d", 31, true), roughness: .28,
        clearcoat: .72, clearcoatRoughness: .24,
    });
    const table = mesh(scene, plate(15, 11.6, .18, .9), felt, [0, -.10, 0]);
    table.rotation.x = -Math.PI / 2;
    const tableEdge = mesh(scene, plate(15.22, 11.76, .27, .98), darkWood, [0, -.31, 0]);
    tableEdge.rotation.x = -Math.PI / 2;

    lathe(scene, [[0, .035], [2.65, .035], [2.89, .09], [3.04, .20], [3.07, .38], [3.04, .58],
        [2.94, .80], [2.82, .96], [2.69, .99], [2.60, .85], [2.56, .74], [2.43, .69]], darkWood);
    band(scene, 3.015, .034, .27, darkBrass);
    band(scene, 2.97, .057, .69, brass);
    band(scene, 2.805, .043, .941, bright);
    band(scene, 2.599, .028, .851, darkBrass);
    lathe(scene, [[2.34, .685], [2.47, .715], [2.55, .773], [2.66, .872], [2.745, .95]], wood);

    const rotor = new THREE.Group();
    scene.add(rotor);
    lathe(rotor, [[0, .62], [1.32, .62], [1.68, .68], [2.31, .75], [2.42, .79], [2.40, .825],
        [2.03, .79], [1.46, .74], [1.2, .79], [.82, .82], [.26, .86], [0, .89]], wood);
    const numberBand = mesh(rotor, new THREE.PlaneGeometry(4.87, 4.87), new THREE.MeshStandardMaterial({
        map: numbersTexture(order, reds), transparent: true, roughness: .56, metalness: .05,
    }), [0, .835, 0]);
    numberBand.rotation.x = -Math.PI / 2;

    const pocketMats = {
        green: standard("#11865a", .22, .45),
        red: standard("#991e2a", .18, .48),
        black: standard("#0b0f13", .13, .5),
    };
    const separator = new THREE.BoxGeometry(.65, .065, .018);
    for (let index = 0; index < order.length; index += 1) {
        const number = order[index];
        const angle = angleOf(number);
        const color = number === 0 ? "green" : reds.has(number) ? "red" : "black";
        mesh(rotor, wedge(1.34, 1.985, angle - arc / 2, angle + arc / 2, .801), pocketMats[color]);
        const bar = mesh(rotor, separator, brass);
        const divider = angle + arc / 2;
        polar(bar.position, divider, 1.662, .835);
        bar.rotation.y = -divider;
    }
    band(rotor, 1.323, .021, .812, bright);
    band(rotor, 2.009, .019, .84, darkBrass);
    band(rotor, 2.43, .023, .84, darkBrass);
    lathe(rotor, [[0, .88], [.41, .88], [.68, .83], [1.2, .811], [1.29, .804]], wood);
    lathe(rotor, [[0, .82], [.28, .82], [.31, .89], [.23, .95], [.14, 1.0], [.10, 1.16],
        [.16, 1.21], [.15, 1.26], [.07, 1.33], [.06, 1.37], [0, 1.38]], bright);
    const spindleKnob = new THREE.SphereGeometry(.071, 16, 12);
    for (let i = 0; i < 4; i += 1) {
        const armAngle = i * Math.PI / 2 + Math.PI / 4;
        const arm = mesh(rotor, new THREE.CylinderGeometry(.024, .034, .66, 12), brass);
        polar(arm.position, armAngle, .38, 1.16);
        arm.rotation.z = Math.PI / 2;
        arm.rotation.y = -armAngle;
        const knob = mesh(rotor, spindleKnob, bright);
        polar(knob.position, armAngle, .70, 1.155);
    }

    chipStack(scene, -3.4, .7, 5, "#a8362e", .6, brass);
    chipStack(scene, -3.85, 1, 8, "#168573", 1.4, brass);
    chipStack(scene, -3.25, 1.2, 3, "#be8134", 1.3, brass);
    chipStack(scene, 2.75, 2.1, 4, "#238776", .8, brass);
    chipStack(scene, 3.22, 1.8, 6, "#962d36", .3, brass);
    chipStack(scene, 3.22, 2.4, 1, "#c98f42", 1.7, brass);

    const ball = mesh(scene, new THREE.SphereGeometry(.071, 20, 14), standard("#fff1d2", .21, .19));
    const trail = Array.from({ length: 10 }, (_, index) => {
        const sprite = mesh(scene, ball.geometry, new THREE.MeshBasicMaterial({
            color: "#eaf7ce", transparent: true, depthWrite: false, opacity: .31 * (1 - index / 10),
        }));
        sprite.scale.setScalar(1 - index * .06);
        return sprite;
    });

    const highlight = mesh(rotor, wedge(1.35, 1.98, -arc * .47, arc * .47, .806),
        new THREE.MeshBasicMaterial({ color: "#ffe59d", transparent: true, depthWrite: false, opacity: .33 }));
    const burst = makeBurst(scene, { seed: 782, count: 53, spread: .62, size: .15 });
    const landing = new THREE.Vector3();
    let state = initial;
    let animation;

    function update(next) {
        state = next;
        if (!state.motion) animation = null;
        if (state.motion && state.spin && animation?.started !== state.spin.started) {
            const from = restingYaw(state.visible);
            const to = from + TAU * 3 + wrap(restingYaw(state.spin.target) - from);
            const startAngle = state.visible === null ? -1.05 : VIEW_ANGLE;
            const ballTravel = TAU * 6 + wrap(VIEW_ANGLE - startAngle);
            const yawAt = (t) => mix(from, to, outCubic(t));
            const orbit = (t) => startAngle + ballTravel * outCubic(t);
            const lockAt = .72;
            const target = state.spin.target;
            const lockedStart = angleOf(target) - yawAt(lockAt);
            const correction = nearAngle(lockedStart, orbit(lockAt)) - lockedStart;
            animation = { ...state.spin, yawAt, orbit, target, correction, lockAt };
        }
    }

    function locate(progress, target, active) {
        const { yawAt, orbit, correction, lockAt } = animation;
        const yaw = yawAt(progress);
        const lock = smooth((progress - lockAt) / (1 - lockAt));
        const angle = mix(orbit(progress), angleOf(target) - yaw + correction, lock);
        const inward = smooth((progress - .54) / .42);
        const hop = Math.abs(Math.sin((progress - .54) * TAU * 13)) * .13 * (1 - inward)
            * smooth((progress - .54) / .06);
        polar(active.position, angle, mix(2.635, 1.69, inward), mix(.985, .891, inward) + hop);
    }

    function frame(now) {
        if (animation) {
            const elapsed = now - animation.started;
            const progress = clamp(elapsed / animation.duration);
            const { target } = animation;
            rotor.rotation.y = animation.yawAt(progress);
            locate(progress, target, ball);
            for (let i = 0; i < trail.length; i += 1) {
                trail[i].visible = progress < .77 && progress > .02;
                locate(clamp(progress - (i + 1) * .00165), target, trail[i]);
            }
            const settled = elapsed >= animation.duration && !state.spin;
            if (settled) animation.settledAt ??= now;
            const after = settled ? (now - animation.settledAt) / 1000 : -1;
            const won = settled && state.visible === target && state.win;
            highlight.visible = progress >= .98;
            highlight.rotation.y = -angleOf(target);
            highlight.material.opacity = .24 + .22 * (1 - clamp(after / 1.3));
            aim(.19 * smooth(progress / .18), .19 * smooth(progress / .48), .12 * smooth((progress - .50) / .50));
            landing.copy(ball.position);
            burst(won ? after : -1, landing);
            if (after > 1.9) {
                animation = null;
            } else {
                return { active: true, phase: after < 0 ? "spinning" : won ? "win" : "landed" };
            }
        }

        rotor.rotation.y = restingYaw(state.visible);
        const position = state.visible === null ? -1.05 : VIEW_ANGLE;
        polar(ball.position, position, state.visible === null ? 2.635 : 1.69, state.visible === null ? .985 : .891);
        for (const mark of trail) mark.visible = false;
        highlight.visible = state.visible !== null;
        if (highlight.visible) highlight.rotation.y = -angleOf(state.visible);
        highlight.material.opacity = .30;
        aim(0, 0, state.visible === null ? 0 : .10);
        burst(-1, landing);
        return { active: false, phase: null };
    }

    return { scene, camera, update, frame };
}
