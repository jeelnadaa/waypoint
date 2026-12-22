// Films need byte ranges (iPhones refuse to play without them); static assets may answer with the whole file, so the worker cuts out the part.
import sizes from './sizes.json'; // written by build.mjs: the asset service does not tell the worker how long a file is

export default {
  async fetch(request, env) {
    const range = /^bytes=(\d*)-(\d*)$/.exec(request.headers.get('range') ?? '');
    const whole = await env.ASSETS.fetch(new Request(request.url, { method: request.method }));
    const size = sizes[new URL(request.url).pathname];
    const headers = new Headers(whole.headers);
    headers.set('accept-ranges', 'bytes');
    headers.set('cache-control', 'public, max-age=86400');
    if (whole.status !== 200 || !range || !size || !whole.body || (!range[1] && !range[2])) return new Response(whole.body, { status: whole.status, headers });

    const from = range[1] ? Number(range[1]) : Math.max(0, size - Number(range[2]));
    const to = range[1] && range[2] ? Math.min(Number(range[2]), size - 1) : size - 1;
    if (from > to || from >= size) { await whole.body.cancel(); return new Response(null, { status: 416, headers: { 'content-range': `bytes */${size}` } }); }

    let at = 0;
    const { readable, writable } = new FixedLengthStream(to - from + 1);
    const out = writable.getWriter(), input = whole.body.getReader();
    (async () => {
      try {
        for (;;) {
          const { done, value } = await input.read();
          if (done) break;
          const a = Math.max(0, from - at), b = Math.min(value.length, to + 1 - at);
          if (b > a) await out.write(value.subarray(a, b));
          at += value.length;
          if (at > to) { await input.cancel(); break; }
        }
        await out.close();
      } catch (e) { await out.abort(e).catch(() => {}); }
    })();
    headers.set('content-range', `bytes ${from}-${to}/${size}`);
    headers.set('content-length', String(to - from + 1));
    return new Response(readable, { status: 206, headers });
  },
};
