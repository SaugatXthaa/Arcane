/**
 * Desuka MPV shader engine — runs the real Anime4K GLSL shaders from the
 * mpv-desuka pack (https://github.com/AlwaysBorderRadius/mpv-desuka) inside a
 * WebGL2 pass runner. The shader files are shipped verbatim under
 * /shaders/*.glsl and parsed at runtime (mpv "user shader" format:
 * //!DESC / //!HOOK / //!BIND / //!SAVE / //!WIDTH / //!HEIGHT /
 * //!COMPONENTS / //!WHEN).
 *
 * MIT © bloc97 (Anime4K) — see files for the full license header.
 */
export type SfxPass = {
  desc: string;
  hook: string;
  binds: string[];
  save: string | null;
  widthExpr: string | null;
  heightExpr: string | null;
  components: number;
  whenExpr: string | null;
  body: string;
};

export const ANIME4K_MODES: Record<number, { label: string; files: string[] }> = {
  0: { label: "Off", files: [] },
  1: {
    label: "Anime4K: Mode A (HQ)",
    files: ["Anime4K_Clamp_Highlights", "Anime4K_Restore_CNN_VL", "Anime4K_Upscale_CNN_x2_VL", "Anime4K_AutoDownscalePre_x2", "Anime4K_AutoDownscalePre_x4", "Anime4K_Upscale_CNN_x2_M"],
  },
  2: {
    label: "Anime4K: Mode B (HQ)",
    files: ["Anime4K_Clamp_Highlights", "Anime4K_Restore_CNN_Soft_VL", "Anime4K_Upscale_CNN_x2_VL", "Anime4K_AutoDownscalePre_x2", "Anime4K_AutoDownscalePre_x4", "Anime4K_Upscale_CNN_x2_M"],
  },
  3: {
    label: "Anime4K: Mode C (HQ)",
    files: ["Anime4K_Clamp_Highlights", "Anime4K_Upscale_Denoise_CNN_x2_VL", "Anime4K_AutoDownscalePre_x2", "Anime4K_AutoDownscalePre_x4", "Anime4K_Upscale_CNN_x2_M"],
  },
  4: {
    label: "Anime4K: Mode A+A (HQ)",
    files: ["Anime4K_Clamp_Highlights", "Anime4K_Restore_CNN_VL", "Anime4K_Upscale_CNN_x2_VL", "Anime4K_Restore_CNN_M", "Anime4K_AutoDownscalePre_x2", "Anime4K_AutoDownscalePre_x4", "Anime4K_Upscale_CNN_x2_M"],
  },
  5: {
    label: "Anime4K: Mode B+B (HQ)",
    files: ["Anime4K_Clamp_Highlights", "Anime4K_Restore_CNN_Soft_VL", "Anime4K_Upscale_CNN_x2_VL", "Anime4K_AutoDownscalePre_x2", "Anime4K_AutoDownscalePre_x4", "Anime4K_Restore_CNN_Soft_M", "Anime4K_Upscale_CNN_x2_M"],
  },
  6: {
    label: "Anime4K: Mode C+A (HQ)",
    files: ["Anime4K_Clamp_Highlights", "Anime4K_Upscale_Denoise_CNN_x2_VL", "Anime4K_AutoDownscalePre_x2", "Anime4K_AutoDownscalePre_x4", "Anime4K_Restore_CNN_M", "Anime4K_Upscale_CNN_x2_M"],
  },
};

const DEBAND_FILES = ["noise_static_luma.hook", "noise_static_chroma.hook"];

/** Parse an mpv user-shader file into passes. */
export function parseSfx(src: string): SfxPass[] {
  const lines = src.split("\n");
  const passes: SfxPass[] = [];
  let cur: Partial<SfxPass> | null = null;
  let body: string[] = [];

  const flush = () => {
    if (!cur) return;
    passes.push({
      desc: cur.desc || "pass",
      hook: cur.hook || "MAIN",
      binds: cur.binds || [],
      save: cur.save ?? null,
      widthExpr: cur.widthExpr ?? null,
      heightExpr: cur.heightExpr ?? null,
      components: cur.components ?? 4,
      whenExpr: cur.whenExpr ?? null,
      body: body.join("\n"),
    });
    cur = null;
    body = [];
  };

  for (const raw of lines) {
    const m = raw.match(/^\/\/!(\w+)\s*(.*)$/);
    if (m) {
      const key = m[1];
      const rest = m[2];
      if (key === "DESC") {
        flush();
        cur = { desc: rest.trim(), hook: "MAIN", binds: [], components: 4 };
        continue;
      }
      if (!cur) continue;
      if (key === "HOOK") cur.hook = rest.trim().split(/\s+/)[0];
      else if (key === "BIND") cur.binds!.push(rest.trim());
      else if (key === "SAVE") cur.save = rest.trim();
      else if (key === "WIDTH") cur.widthExpr = rest.trim();
      else if (key === "HEIGHT") cur.heightExpr = rest.trim();
      else if (key === "COMPONENTS") cur.components = parseInt(rest.trim(), 10) || 4;
      else if (key === "WHEN") cur.whenExpr = (cur.whenExpr ? cur.whenExpr + " " : "") + rest.trim();
      // PARAM / OPTIONS / TEXTURE / TRANSFORM / OPTS not used by the Anime4K set
      continue;
    }
    if (cur) body.push(raw);
  }
  flush();
  return passes;
}

/** Evaluate an mpv RPN size/when expression like "OUTPUT.w MAIN.w / 1.200 >". */
export function evalExpr(expr: string, refs: Record<string, number>): number | null {
  const toks = expr.split(/\s+/).filter(Boolean);
  const st: number[] = [];
  for (const t of toks) {
    if (/^-?\d+(\.\d+)?$/.test(t)) st.push(parseFloat(t));
    else if (t.endsWith(".w") || t.endsWith(".h")) {
      const v = refs[t];
      if (v === undefined) return null;
      st.push(v);
    } else if (["*", "/", "+", "-", ">", "<", ">=", "<=", "==", "%"].includes(t)) {
      const b = st.pop();
      const a = st.pop();
      if (a === undefined || b === undefined) return null;
      switch (t) {
        case "*": st.push(a * b); break;
        case "/": st.push(b !== 0 ? a / b : 0); break;
        case "+": st.push(a + b); break;
        case "-": st.push(a - b); break;
        case ">": st.push(a > b ? 1 : 0); break;
        case "<": st.push(a < b ? 1 : 0); break;
        case ">=": st.push(a >= b ? 1 : 0); break;
        case "<=": st.push(a <= b ? 1 : 0); break;
        case "==": st.push(a === b ? 1 : 0); break;
        case "%": st.push(b !== 0 ? a % b : 0); break;
      }
    } else return null; // unknown token → skip pass
  }
  return st.pop() ?? null;
}

interface Target {
  tex: WebGLTexture;
  fbo: WebGLFramebuffer;
  w: number;
  h: number;
}

const VERT = `#version 300 es
in vec2 a_pos;
out vec2 v_uv;
void main() {
  v_uv = a_pos * 0.5 + 0.5;
  gl_Position = vec4(a_pos, 0.0, 1.0);
}`;

/** Display blit: flips Y so the video appears upright on the canvas. */
const DISPLAY_FRAG = `#version 300 es
precision highp float;
uniform sampler2D u_tex;
in vec2 v_uv;
out vec4 fragColor;
void main() {
  fragColor = texture(u_tex, vec2(v_uv.x, 1.0 - v_uv.y));
}`;

export class DesukaRenderer {
  private gl: WebGL2RenderingContext;
  private canvas: HTMLCanvasElement;
  private video: HTMLVideoElement;
  private videoTex: WebGLTexture | null = null;
  private main: Target | null = null;
  private named = new Map<string, Target>();
  private programs = new Map<SfxPass, { prog: WebGLProgram; uniforms: Map<string, { loc: WebGLUniformLocation | null; unit: number; ptLoc: WebGLUniformLocation | null; sizeLoc: WebGLUniformLocation | null }> }>();
  private vao: WebGLVertexArrayObject | null = null;
  private displayProg: WebGLProgram | null = null;
  private chain: SfxPass[] = [];
  private raf = 0;
  private mode = 0;
  private deband = false;
  private loadedFiles = new Map<string, string>();
  private failed = false;
  private floatCapable = false;

  constructor(canvas: HTMLCanvasElement, video: HTMLVideoElement) {
    this.canvas = canvas;
    this.video = video;
    const gl = canvas.getContext("webgl2", { alpha: false, antialias: false, premultipliedAlpha: false, preserveDrawingBuffer: true });
    if (!gl) throw new Error("WebGL2 unavailable");
    this.gl = gl;
    this.floatCapable = !!gl.getExtension("EXT_color_buffer_float");
    // fullscreen quad
    const buf = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, buf);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    this.vao = gl.createVertexArray();
    gl.bindVertexArray(this.vao);
    gl.enableVertexAttribArray(0);
    gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
    gl.bindVertexArray(null);
    // display program
    this.displayProg = this.compile(VERT, DISPLAY_FRAG);
  }

  private compile(vert: string, frag: string): WebGLProgram {
    const gl = this.gl;
    const mk = (type: number, src: string) => {
      const sh = gl.createShader(type)!;
      gl.shaderSource(sh, src);
      gl.compileShader(sh);
      if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) {
        const log = gl.getShaderInfoLog(sh);
        gl.deleteShader(sh);
        throw new Error(`shader compile failed: ${log?.slice(0, 400)}`);
      }
      return sh;
    };
    const p = gl.createProgram()!;
    const vs = mk(gl.VERTEX_SHADER, vert);
    const fs = mk(gl.FRAGMENT_SHADER, frag);
    gl.attachShader(p, vs);
    gl.attachShader(p, fs);
    gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) {
      const log = gl.getProgramInfoLog(p);
      throw new Error(`program link failed: ${log?.slice(0, 400)}`);
    }
    return p;
  }

  private buildFrag(pass: SfxPass): string {
    const binds = pass.binds.length ? pass.binds : ["HOOKED"];
    const head: string[] = [
      "#version 300 es",
      "precision highp float;",
      "in vec2 v_uv;",
      "out vec4 fragColor;",
    ];
    binds.forEach((name, i) => {
      head.push(`uniform sampler2D u${i};`);
      head.push(`uniform vec2 u${i}_pt;`);
      head.push(`uniform vec2 u${i}_size;`);
      head.push(`#define ${name}_tex(p) texture(u${i}, p)`);
      head.push(`#define ${name}_texOff(o) texture(u${i}, v_uv + (o) * u${i}_pt)`);
      head.push(`#define ${name}_pos v_uv`);
      head.push(`#define ${name}_pt u${i}_pt`);
      head.push(`#define ${name}_size u${i}_size`);
    });
    head.push("precision highp int;");
    head.push(pass.body);
    head.push("void main() { fragColor = hook(); }");
    return head.join("\n");
  }

  private async fetchFile(name: string): Promise<string> {
    const hit = this.loadedFiles.get(name);
    if (hit) return hit;
    const res = await fetch(`/shaders/${name}`, { cache: "force-cache" });
    if (!res.ok) throw new Error(`shader ${name} unavailable`);
    const src = await res.text();
    this.loadedFiles.set(name, src);
    return src;
  }

  /** (Re)build the pass chain for a mode. mode 0 = off. */
  async setMode(mode: number, deband: boolean): Promise<void> {
    this.mode = mode;
    this.deband = deband;
    this.chain = [];
    for (const p of this.programs.values()) this.gl.deleteProgram(p.prog);
    this.programs.clear();
    this.named.forEach((t) => this.destroyTarget(t));
    this.named.clear();

    const files = [...(ANIME4K_MODES[mode]?.files || [])];
    if (files.length === 0 && !deband) {
      this.failed = false;
      return; // shaders off
    }
    try {
      for (const f of files) {
        const src = await this.fetchFile(`${f}.glsl`);
        this.chain.push(...parseSfx(src));
      }
      if (deband) {
        for (const f of DEBAND_FILES) {
          const src = await this.fetchFile(f);
          this.chain.push(...parseSfx(src));
        }
      }
      // compile all pass programs up front (fail fast → caller falls back to off)
      for (const pass of this.chain) {
        const frag = this.buildFrag(pass);
        const prog = this.compile(VERT, frag);
        const uniforms = new Map<string, { loc: WebGLUniformLocation | null; unit: number; ptLoc: WebGLUniformLocation | null; sizeLoc: WebGLUniformLocation | null }>();
        const binds = pass.binds.length ? pass.binds : ["HOOKED"];
        binds.forEach((name, i) => {
          uniforms.set(name, {
            loc: this.gl.getUniformLocation(prog, `u${i}`),
            unit: i,
            ptLoc: this.gl.getUniformLocation(prog, `u${i}_pt`),
            sizeLoc: this.gl.getUniformLocation(prog, `u${i}_size`),
          });
        });
        this.programs.set(pass, { prog, uniforms });
      }
      this.failed = false;
    } catch (e) {
      // never break playback because of shaders
      this.chain = [];
      this.programs.forEach((p) => this.gl.deleteProgram(p.prog));
      this.programs.clear();
      this.failed = true;
      throw e;
    }
  }

  isFailed() {
    return this.failed;
  }

  private ensureTarget(key: string | null, w: number, h: number): Target {
    const storeKey = key ?? "__out__";
    const existing = this.named.get(storeKey);
    if (existing && existing.w === w && existing.h === h) return existing;
    if (existing) this.destroyTarget(existing);
    const gl = this.gl;
    const tex = gl.createTexture()!;
    gl.bindTexture(gl.TEXTURE_2D, tex);
    const internal = this.floatCapable ? gl.RGBA16F : gl.RGBA8;
    gl.texImage2D(gl.TEXTURE_2D, 0, internal, w, h, 0, gl.RGBA, this.floatCapable ? gl.HALF_FLOAT : gl.UNSIGNED_BYTE, null);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    const fbo = gl.createFramebuffer()!;
    gl.bindFramebuffer(gl.FRAMEBUFFER, fbo);
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tex, 0);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    const t: Target = { tex, fbo, w, h };
    this.named.set(storeKey, t);
    return t;
  }

  private destroyTarget(t: Target) {
    if (t.fbo) this.gl.deleteFramebuffer(t.fbo);
    this.gl.deleteTexture(t.tex);
  }

  private uploadVideo(): boolean {
    const gl = this.gl;
    const v = this.video;
    if (v.readyState < 2 || !v.videoWidth) return false;
    const w = v.videoWidth;
    const h = v.videoHeight;
    if (!this.videoTex) {
      this.videoTex = gl.createTexture();
      gl.bindTexture(gl.TEXTURE_2D, this.videoTex);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    }
    gl.bindTexture(gl.TEXTURE_2D, this.videoTex);
    try {
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, v);
    } catch {
      return false;
    }
    this.main = { tex: this.videoTex, fbo: null as unknown as WebGLFramebuffer, w, h };
    return true;
  }

  private refsTable(cw: number, ch: number, mainW: number, mainH: number): Record<string, number> {
    const table: Record<string, number> = {
      "OUTPUT.w": cw,
      "OUTPUT.h": ch,
      "MAIN.w": mainW,
      "MAIN.h": mainH,
      "HOOKED.w": mainW,
      "HOOKED.h": mainH,
    };
    for (const [k, t] of this.named.entries()) {
      table[`${k}.w`] = t.w;
      table[`${k}.h`] = t.h;
    }
    return table;
  }

  /** Render one video frame through the shader chain onto the canvas. */
  private drawFrame(): void {
    const gl = this.gl;
    const cw = this.canvas.width;
    const ch = this.canvas.height;
    if (cw === 0 || ch === 0) return;
    if (!this.uploadVideo()) return;
    gl.bindVertexArray(this.vao);
    gl.viewport(0, 0, cw, ch);

    const active = this.chain.length > 0;
    if (!active) {
      if (this.displayProg && this.main) {
        gl.useProgram(this.displayProg);
        gl.bindFramebuffer(gl.FRAMEBUFFER, null);
        const loc = gl.getUniformLocation(this.displayProg, "u_tex");
        gl.activeTexture(gl.TEXTURE0);
        gl.bindTexture(gl.TEXTURE_2D, this.main.tex);
        gl.uniform1i(loc, 0);
        gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
      }
      gl.bindVertexArray(null);
      return;
    }

    const mainW = this.main!.w;
    const mainH = this.main!.h;

    for (const pass of this.chain) {
      const refs = this.refsTable(cw, ch, this.main?.w ?? mainW, this.main?.h ?? mainH);
      if (pass.whenExpr) {
        const ok = evalExpr(pass.whenExpr, refs);
        if (ok === null || ok <= 0) continue;
      }
      let pw = pass.hook === "MAIN" ? (this.main?.w ?? mainW) : cw;
      let ph = pass.hook === "MAIN" ? (this.main?.h ?? mainH) : ch;
      if (pass.widthExpr) {
        const v = evalExpr(pass.widthExpr, refs);
        if (v !== null && isFinite(v) && v > 0) pw = Math.round(v);
      }
      if (pass.heightExpr) {
        const v = evalExpr(pass.heightExpr, refs);
        if (v !== null && isFinite(v) && v > 0) ph = Math.round(v);
      }
      pw = Math.max(1, pw);
      ph = Math.max(1, ph);

      const out = this.ensureTarget(pass.save, pw, ph);
      const entry = this.programs.get(pass);
      if (!entry) continue;
      gl.useProgram(entry.prog);
      gl.bindFramebuffer(gl.FRAMEBUFFER, out.fbo);
      gl.viewport(0, 0, pw, ph);

      const binds = pass.binds.length ? pass.binds : ["HOOKED"];
      binds.forEach((raw, i) => {
        let tex: WebGLTexture | null = null;
        let tw = 1;
        let th = 1;
        if (raw === "MAIN" || raw === "HOOKED") {
          tex = this.main?.tex ?? null;
          tw = this.main?.w ?? 1;
          th = this.main?.h ?? 1;
        } else {
          const t = this.named.get(raw);
          if (t) {
            tex = t.tex;
            tw = t.w;
            th = t.h;
          }
        }
        gl.activeTexture(gl.TEXTURE0 + i);
        gl.bindTexture(gl.TEXTURE_2D, tex);
        const u = entry.uniforms.get(raw);
        if (u) {
          if (u.loc) gl.uniform1i(u.loc, i);
          if (u.ptLoc) gl.uniform2f(u.ptLoc, 1 / tw, 1 / th);
          if (u.sizeLoc) gl.uniform2f(u.sizeLoc, tw, th);
        }
      });

      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);

      if (pass.save) {
        if (pass.save === "MAIN") this.main = out;
      } else {
        this.main = out;
      }
    }

    // final blit to canvas
    if (this.displayProg && this.main) {
      gl.bindFramebuffer(gl.FRAMEBUFFER, null);
      gl.viewport(0, 0, cw, ch);
      gl.useProgram(this.displayProg);
      const loc = gl.getUniformLocation(this.displayProg, "u_tex");
      gl.activeTexture(gl.TEXTURE0);
      gl.bindTexture(gl.TEXTURE_2D, this.main.tex);
      gl.uniform1i(loc, 0);
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    }
    gl.bindVertexArray(null);
  }

  start() {
    const loop = () => {
      try {
        this.drawFrame();
      } catch {
        /* keep playing */
      }
      this.raf = requestAnimationFrame(loop);
    };
    if (!this.raf) this.raf = requestAnimationFrame(loop);
  }

  stop() {
    if (this.raf) {
      cancelAnimationFrame(this.raf);
      this.raf = 0;
    }
  }

  currentMode() {
    return this.mode;
  }

  currentDeband() {
    return this.deband;
  }

  dispose() {
    this.stop();
    this.programs.forEach((p) => this.gl.deleteProgram(p.prog));
    this.programs.clear();
    this.named.forEach((t) => this.destroyTarget(t));
    this.named.clear();
    if (this.videoTex) this.gl.deleteTexture(this.videoTex);
    if (this.displayProg) this.gl.deleteProgram(this.displayProg);
    this.chain = [];
  }
}
