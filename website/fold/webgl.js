// Fold8 geometry: Ye Joo Park, react-3d-mockups 7e4e989 (MIT, fold8-license.txt).
import * as THREE from './three.min.js';

// Both inner halves share one texture and the same vertices along the hinge.
function screen(display, image, inner) {
  const { width, height, radius } = display;
  const geometry = new THREE.PlaneGeometry(width, height, inner ? 2 : 1, 1);
  const page = new THREE.CanvasTexture(image);
  page.anisotropy = 4;
  const material = new THREE.ShaderMaterial({
    uniforms: {
      page: { value: page }, size: { value: new THREE.Vector2(width, height) },
      radius: { value: radius }, angle: { value: 0 }
    },
    vertexShader: `varying vec2 coord; varying vec3 normalV, lidNormal, eye;
      uniform float angle;
      void main() {
        coord=uv;
        vec3 p=position;
        if(p.x<0.)p.xz=vec2(p.x*cos(angle),-p.x*sin(angle));
        vec4 v=modelViewMatrix*vec4(p,1.);
        eye=-v.xyz;normalV=normalMatrix*normal;
        lidNormal=normalMatrix*vec3(sin(angle),0.,cos(angle));
        gl_Position=projectionMatrix*v;
      }`,
    fragmentShader: `varying vec2 coord; varying vec3 normalV, lidNormal, eye;
      uniform sampler2D page; uniform vec2 size; uniform float radius, angle;
      void main() {
        vec2 q=(abs(coord-.5)-.5)*size+radius;
        if(length(max(q,0.))>radius)discard;
        vec3 n=normalize(mix(lidNormal,normalV,smoothstep(.46,.54,coord.x)));
        float fres=1.-abs(dot(n,normalize(eye)));
        float strip=coord.x*.8+coord.y*.42+normalV.x*.37+.35*angle;
        float sheen=1.-smoothstep(0.,.24,abs(strip-.44));
        vec3 rgb=texture2D(page,coord).rgb;
        rgb*=1.-.27*fres*fres-.12*sin(angle*.5);
        rgb+=vec3(1.,.94,.98)*(.058*sheen+.088*fres*fres);
        gl_FragColor=vec4(rgb,1.);
      }`
  });
  const plane = new THREE.Mesh(geometry, material);
  plane.frustumCulled = false;
  return plane;
}

// Studio lights reflected in the frame, without loading an environment map.
function finish(obj) {
  if (!obj.isMesh) return;
  const old = obj.material;
  obj.material = new THREE.ShaderMaterial({
    side: old.side,
    uniforms: {
      color: { value: old.color.clone().convertLinearToSRGB() },
      metal: { value: old.metalness }, polish: { value: old.roughness }
    },
    vertexShader: `varying vec3 eye, N;
      void main() {
        vec4 v=modelViewMatrix*vec4(position,1.);
        eye=-v.xyz; N=normalMatrix*normal; gl_Position=projectionMatrix*v;
      }`,
    fragmentShader: `varying vec3 eye, N; uniform vec3 color; uniform float metal, polish;
      void main() {
        vec3 n=normalize(N),v=normalize(eye);vec3 R=reflect(-v,n);
        float band=R.y+.27*R.x-.16*R.z;
        float spec=.17+.24*smoothstep(-.95,.85,band)+.19*cos(13.*band);
        spec+=.78*exp(-pow(abs((band-.25)*10.),2.))+.78*exp(-pow(abs((band+.81)*7.),2.));
        spec+=.7*exp(-pow(abs((R.x-.69)*17.),2.));
        spec*=.88+.12*R.z;
        float f=1.-abs(dot(n,v));
        vec3 frame=color*(.42+spec*.67)+vec3(.99,.94,.99)*(metal*spec*.51+.23*f*f);
        if(polish<.16)frame=color*.62+vec3(1.,.93,.96)*(.012+spec*.044+.17*f*f*f);
        gl_FragColor=vec4(frame,1.);
      }`
  });
  old.dispose();
}

export async function createRenderer(stage, context) {
  const url = new URL('fold8.glb', import.meta.url);
  const { scene } = await new THREE.GLTFLoader().loadAsync(url.href);
  const renderer = new THREE.WebGLRenderer({ canvas: context.canvas, context, alpha: true, antialias: true });
  const model = scene.getObjectByName('Galaxy_Z_Fold8');
  const { spec, lift } = model.userData;
  const lid = model.getObjectByName('Cover'), hinge = model.getObjectByName('Hinge');
  const camera = new THREE.PerspectiveCamera(30, 760 / 640, .5, 30);
  const pivot = new THREE.Group();
  scene.add(pivot);
  pivot.add(model);
  model.traverse(finish);
  const outer = screen(spec.closed.display, stage.querySelector('#front img'), false);
  const inner = screen(spec.open.display, stage.querySelector('#right img'), true);
  outer.rotation.y = Math.PI;
  const reach = spec.open.body.depth + lift;
  outer.position.set(-(spec.open.body.width - spec.closed.body.width) / 2, 0, -reach - .007);
  lid.add(outer);
  model.add(inner);
  inner.renderOrder = 10;
  const viewer = new THREE.Vector3();
  const unit = 161.4 / spec.open.body.width;
  camera.position.z = 415 / unit;
  let resolution = 0;

  return ({ fold, yaw, pitch, roll, scale, offX, offZ, bob }) => {
    const target = Math.round(Math.max(.72, Math.min(1.85, devicePixelRatio * stage.clientWidth / 760 * 1.45)) * 760);
    if (resolution !== target) {
      renderer.setSize(target, Math.round(target * 640 / 760), false);
      resolution = target;
    }
    inner.material.uniforms.angle.value = fold;
    lid.rotation.y = fold;
    hinge.rotation.y = fold / 2;
    // The barrel retracts behind the display as the phone opens.
    const f = Math.sin(fold / 2);
    hinge.visible = f > .001;
    hinge.children[0].position.z = (reach - spec.hinge.overhang) * (1 - Math.cos(fold / 2));
    hinge.scale.set(Math.max(.01, f), 1, 1);
    hinge.position.z = -.001;
    pivot.rotation.set(-pitch, yaw, -roll, 'ZXY');
    model.position.set(-offX / unit, 0, -offZ / unit);
    // Once both faces are visible, composite the OLED last so metal edges never bleed through.
    inner.material.depthTest = lid.worldToLocal(viewer.copy(camera.position)).z <= 0;
    camera.fov = 2 * Math.atan(320 / (415 * scale)) * 180 / Math.PI;
    camera.updateProjectionMatrix();
    camera.projectionMatrix.elements[9] = (bob - 320) / 320;
    renderer.render(scene, camera);
  };
}
