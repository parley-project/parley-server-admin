/*
 * Runs a server's own page. It is loaded into a sandboxed frame with an origin of its own, so the page can't reach this
 * application, its sign-in or the network: all it can do is ask the application, by messages, to pass a request to its
 * own server. The application sends the page's script and styles, and the look, once the frame says it is ready.
 */
(function () {
	'use strict';

	var host = window.parent;
	var waiting = {};
	var last = 0;

	function send(message) { host.postMessage(message, '*'); }

	// what a page's mount is given: the same as if it ran in the application itself
	function call(method, path, body) {
		return new Promise(function (ok, no) {
			last += 1;
			waiting[last] = { ok: ok, no: no };
			send({ parley: 'call', n: last, method: method, path: path, body: body });
		});
	}

	function style(css) {
		var el = document.createElement('style');
		el.textContent = css;
		document.head.appendChild(el);
	}

	function theme(name) { document.documentElement.setAttribute('data-theme', name); }

	function open(message) {
		theme(message.theme);
		style(message.look);
		// the card the application shows the page in is its own: here there is only its inside
		style('html, body { background: transparent !important; min-height: 0; margin: 0; } '
			+ 'body.card { border: 0; padding: 2px; border-radius: 0; overflow: auto; }');
		style(message.styles);
		var box = document.createElement('div');
		document.body.appendChild(box);
		var url = URL.createObjectURL(new Blob([message.script], { type: 'text/javascript' }));
		import(url).then(function (page) {
			return page.mount(box, { call: call });
		}).catch(function (e) {
			send({ parley: 'failed', message: String(e && e.message || e) });
		}).then(function () { URL.revokeObjectURL(url); });
	}

	window.addEventListener('message', function (event) {
		if (event.source !== host || !event.data) { return; }
		var message = event.data;
		if (message.parley === 'page') { open(message); return; }
		if (message.parley === 'theme') { theme(message.theme); return; }
		if (message.parley !== 'reply' || !waiting[message.n]) { return; }
		var w = waiting[message.n];
		delete waiting[message.n];
		if (message.error === undefined) { w.ok(message.data); } else { w.no(new Error(message.error)); }
	});

	send({ parley: 'ready' });
}());
