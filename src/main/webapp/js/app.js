// The pages: what is installed, installing a server in four steps, and the settings of one installed server, to see
// and to change. Nothing here knows about any one kind of server: the settings come from the server (GET api/servers/<id>).
(function () {
	'use strict';

	var STEPS = ['Server', 'Name', 'Settings', 'Review'];
	var $ = function (id) { return document.getElementById(id); };
	var servers = [];
	var groups = [];
	var wizard = null;   // { step, id, detail, name, values }
	var current = null;  // the installed server on view: { setup, form }

	function make(tag, text, className) {
		var e = document.createElement(tag);
		if (text !== undefined && text !== null) { e.textContent = text; }
		if (className) { e.className = className; }
		return e;
	}

	// what a person is told when the administration answers with something other than what was asked: in plain words, never the status code
	function plain(status) {
		if (status === 401) { return 'You are signed out. Sign in again.'; }
		if (status === 403) { return 'You are not allowed to do that.'; }
		if (status === 404) { return 'That no longer exists. It may have been deleted.'; }
		if (status === 409) { return 'That conflicts with something that is already there.'; }
		if (status === 422) { return 'Some of what was entered can\u2019t be used.'; }
		if (status === 503) { return 'The process that runs the servers can\u2019t be reached.'; }
		if (status >= 500) { return 'Something went wrong in the administration. Try again; if it happens again, look in its log.'; }
		return 'That could not be done.';
	}

	// the session's token, given with every answer to a signed in person and sent back with every change
	var csrf = '';

	function api(method, path, body) {
		var options = { method: method, headers: { 'Accept': 'application/json', 'X-Admin-Web': '1' } };
		if (csrf) { options.headers['X-Admin-Csrf'] = csrf; }
		if (body !== undefined) {
			options.headers['Content-Type'] = 'application/json';
			options.body = JSON.stringify(body);
		}
		return fetch('api/' + path, options).then(function (r) {
			csrf = r.headers.get('X-Admin-Csrf') || csrf;
			return r.text().then(function (text) {
				var data = null;
				try { data = text ? JSON.parse(text) : null; } catch (e) { data = null; }
				if (r.status === 401 && path.indexOf('manager') !== 0 && signedIn) { signedOut(); }
				return { status: r.status, data: data };
			});
		});
	}

	function problem(text) {
		$('problem').textContent = text || '';
		$('problem').hidden = !text;
	}
	function flash(text) {
		$('flash').textContent = text || '';
		$('flash').hidden = !text;
	}
	function show(name) {
		['dashboard', 'home', 'wizard', 'setup', 'groupPage', 'globalPage', 'javaPage', 'logsPage', 'serverPage'].forEach(function (s) { $(s).hidden = s !== name; });
		// a server's own page is taken away when it is left
		if (name !== 'serverPage') { leaveServerPage(); }
		// the side's link for the page on view
		var links = document.querySelectorAll('.nav a');
		for (var i = 0; i < links.length; i++) {
			var page = name === 'dashboard' ? '#/dashboard' : name === 'wizard' ? '#/install' : name === 'javaPage' ? '#/java' : name === 'logsPage' ? '#/logs' : '#/';
			links[i].classList.toggle('active', links[i].getAttribute('href') === page);
		}
	}
	function labelOf(kind) {
		var found = servers.filter(function (s) { return s.id === kind; })[0];
		return found ? found.label : kind;
	}

	// what a person is told of a server's state: running, stopped, off or failed, and whether its settings wait for a restart
	function stateText(s) {
		if (!s.state) { return '\u2014'; }
		var words = { RUNNING: 'Running', STOPPED: 'Stopped', OFF: 'Off', FAILED: 'Failed' };
		return (words[s.state] || s.state) + (s.restartNeeded ? ' (restart to apply new settings)' : '');
	}

	// ---------------------------------------------------------------- the process that runs the servers

	var signedIn = false;
	var signedInAs = '';
	var startedBy = ''; // 'system' (a service) or 'admin' (this page started it)
	var canStart = false; // nothing answers, and this page may start the process

	// shows who is signed in to the process, or why not; true when the servers can be used
	function refreshManager() {
		return api('GET', 'manager').then(function (r) {
			var d = r.data || {};
			signedIn = !!d.signedIn;
			signedInAs = d.signedInAs || '';
			startedBy = d.startedBy || '';
			canStart = !signedIn && d.reachable === false && !!d.canStart;
			$('startManager').hidden = !canStart;
			$('manager').hidden = false;
			// a value that whoever deployed this page must give is missing: nothing can be done until it is, so there is no sign in
			$('signinForm').hidden = signedIn || !!d.notSetUp;
			$('signout').hidden = !signedIn;
			// only a process this page started is this page's to end; one a service started would be started again by it
			$('shutdown').hidden = !(signedIn && startedBy === 'admin');
			// signed out, the page looks like the other Parley sign in pages
			document.body.classList.toggle('signing-in', !signedIn);
			// the pages and the links to them are for someone who is signed in
			document.querySelector('.nav').hidden = !signedIn;
			var differences = signedIn && d.differences ? d.differences : [];
			var list = $('managerDifferences');
			list.textContent = '';
			differences.forEach(function (text) { list.appendChild(make('li', text)); });
			list.hidden = differences.length === 0;
			$('managerNote').textContent = d.notSetUp
				? d.message
				: signedIn
					? 'Signed in' + (signedInAs ? ' as ' + signedInAs : '') + ' to the process that runs the servers'
						+ (startedBy === 'admin' ? ' (started by this page).' : startedBy === 'system' ? ' (started by the system).' : '.')
						+ (differences.length ? ' It runs with other values than this page was deployed with, so restart it:' : '')
					: d.reachable === false
						? (d.startProblem ? d.startProblem + ' ' : '') + (d.canStart
							? 'The process that runs the servers is not running. Start it, then sign in.'
							: 'The process that runs the servers is not running. A system service starts it on this machine: start that service, then sign in.')
						: d.message || 'The process that runs the servers could not be asked.';
			// nothing to sign in to until it answers: the button tries again
			$('signin').textContent = d.status === 503 || d.reachable === false ? 'Try again' : 'Sign in';
			return signedIn;
		});
	}

	function loadServers() {
		return api('GET', 'servers').then(function (r) {
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || (plain(r.status))); }
			servers = r.data.servers;
			fillServers();
		});
	}

	// the session ended (it was idle for too long, or the application was reloaded): back to the sign in
	function signedOut() {
		signedIn = false;
		servers = [];
		fillServers();
		refreshManager().then(function () {
			route();
			if (!signedIn) {
				$('managerNote').textContent = 'You were signed out, probably because the page was idle for a while. Sign in again.';
			}
		});
	}

	function signIn() {
		problem('');
		api('POST', 'manager/signin', { user: $('user').value, password: $('password').value }).then(function (r) {
			$('password').value = '';
			if (r.status !== 200) {
				return refreshManager().then(function () {
					$('managerNote').textContent = (r.data && r.data.message) || (plain(r.status));
				});
			}
			return refreshManager().then(function (ok) { return ok ? loadServers() : null; }).then(route);
		}).catch(function (e) { problem('Signing in failed: ' + e.message); });
	}

	function startManager() {
		problem('');
		$('startManager').disabled = true;
		api('POST', 'manager/start').then(function (r) {
			$('startManager').disabled = false;
			if (r.status !== 200) { problem((r.data && r.data.message) || (plain(r.status))); return null; }
			return refreshManager().then(route);
		}).catch(function (e) { $('startManager').disabled = false; problem('The process could not be started: ' + e.message); });
	}

	function shutDown() {
		if (!window.confirm('End the process that runs the servers? Every server it runs stops.')) { return; }
		$('shutdown').disabled = true;
		api('POST', 'manager/shutdown').then(function (r) {
			$('shutdown').disabled = false;
			if (r.status !== 200) { problem((r.data && r.data.message) || (plain(r.status))); return null; }
			servers = [];
			fillServers();
			return refreshManager().then(route);
		}).catch(function (e) { $('shutdown').disabled = false; problem('The process could not be ended: ' + e.message); });
	}

	function signOut() {
		api('POST', 'manager/signout').then(function () {
			servers = [];
			fillServers();
			return refreshManager();
		}).then(route);
	}

	// ---------------------------------------------------------------- a form of a server's settings

	// Shows the settings a server describes. values holds what has been set, by key; a setting that is not in it shows the
	// value its group gives it (opts.inherited, by key, from the group opts.groupName), else the server's default.
	// With opts.shared the form is a group's: nothing is filled in with a default, so only what the administrator
	// types is shared. Returns { element, collect(), problems(list) }.
	// ---------------------------------------------------------------- a setting that is a list of records

	// name=a,host=x;name=b,host=y : records separated by ;, fields as name=value separated by commas
	function parseRecords(text) {
		var out = [];
		(text || '').split(';').forEach(function (r) {
			if (!r.trim()) { return; }
			var rec = {};
			r.split(',').forEach(function (f) {
				var i = f.indexOf('=');
				if (i > 0) { rec[f.substring(0, i).trim()] = f.substring(i + 1).trim(); }
			});
			out.push(rec);
		});
		return out;
	}

	function formatRecords(list, fields) {
		return list.map(function (rec) {
			return fields.filter(function (f) { return rec[f.key]; }).map(function (f) { return f.key + '=' + rec[f.key]; }).join(',');
		}).filter(function (r) { return r; }).join(';');
	}

	/** a table of the records of a setting with Add, Edit and Remove; input holds the value the form saves */
	function recordsWidget(s, input, startValue) {
		var wrap = make('div', null, 'records');
		var fields = s.fields || [];
		var older = startValue && startValue.indexOf('=') < 0;
		var list = older ? [] : parseRecords(startValue);
		var table = make('div');
		var edit = make('div');
		edit.hidden = true;
		var add = make('button', 'Add');
		add.type = 'button';
		// the form put another value in the field: the table shows that one
		input.addEventListener('replaced', function () {
			older = !!input.value && input.value.indexOf('=') < 0;
			list = older ? [] : parseRecords(input.value);
			render();
		});
		wrap.appendChild(table);
		wrap.appendChild(edit);
		var actions = make('p', null, 'actions');
		actions.appendChild(add);
		wrap.appendChild(actions);
		if (older) {
			wrap.insertBefore(make('p', 'This is in an older form (' + startValue + '). Adding or changing a record replaces it.', 'note'), table);
		}

		function changed() {
			input.value = formatRecords(list, fields);
			older = false;
			render();
			input.dispatchEvent(new Event('change'));
		}

		function render() {
			table.textContent = '';
			if (!list.length) { table.appendChild(make('p', 'None.', 'note')); return; }
			var t = make('table', null, 'list');
			var head = make('tr');
			fields.forEach(function (f) { head.appendChild(make('th', f.label)); });
			head.appendChild(make('th', ''));
			t.appendChild(head);
			list.forEach(function (rec, i) {
				var row = make('tr');
				fields.forEach(function (f) {
					row.appendChild(make('td', rec[f.key] || ''));
				});
				var td = make('td');
				var e = make('button', 'Edit');
				e.type = 'button';
				e.addEventListener('click', function () { open(i); });
				var r = make('button', 'Remove');
				r.type = 'button';
				r.setAttribute('aria-label', 'Remove ' + (rec[fields[0].key] || ''));
				r.addEventListener('click', function () {
					if (window.confirm('Remove ' + (rec[fields[0].key] || 'this one') + '?')) { list.splice(i, 1); changed(); }
				});
				td.appendChild(e);
				td.appendChild(document.createTextNode(' '));
				td.appendChild(r);
				row.appendChild(td);
				t.appendChild(row);
			});
			table.appendChild(t);
		}

		function open(index) {
			var rec = index >= 0 ? list[index] : {};
			edit.textContent = '';
			edit.hidden = false;
			add.disabled = true;
			var inputs = {};
			fields.forEach(function (f) {
				var w = make('div', null, 'setting');
				var label = make('label', f.label);
				if (f.required) { label.appendChild(make('span', '*', 'req')); }
				var c;
				if (f.type === 'true_false') {
					c = make('select');
					c.appendChild(new Option('', ''));
					['true', 'false'].forEach(function (v) { c.appendChild(new Option(v, v)); });
				} else if (f.type === 'choice' && f.allowed) {
					c = make('select');
					c.appendChild(new Option('', ''));
					f.allowed.forEach(function (v) { c.appendChild(new Option(v, v)); });
				} else {
					c = make('input');
					c.type = 'text';
					c.autocomplete = 'off';
				}
				c.value = rec[f.key] || '';
				inputs[f.key] = c;
				w.appendChild(label);
				w.appendChild(c);
				var help = [];
				if (f.description) { help.push(f.description); }
				if (f.default !== '') { help.push('Default: ' + f.default); }
				if (help.length) { w.appendChild(make('p', help.join(' '), 'help')); }
				edit.appendChild(w);
			});
			var bad = make('p', '', 'field-problem');
			bad.hidden = true;
			edit.appendChild(bad);
			var a = make('p', null, 'actions');
			var ok = make('button', index >= 0 ? 'Done' : 'Add');
			ok.type = 'button';
			var no = make('button', 'Cancel');
			no.type = 'button';
			a.appendChild(ok);
			a.appendChild(no);
			edit.appendChild(a);
			function close() { edit.hidden = true; edit.textContent = ''; add.disabled = false; }
			no.addEventListener('click', close);
			ok.addEventListener('click', function () {
				var next = {};
				var mistake = '';
				fields.forEach(function (f) {
					var v = inputs[f.key].value.trim();
					if (/[,;\r\n]/.test(v)) { mistake = f.label + ' can\u2019t hold a comma, a semicolon or a line break.'; }
					if (v) { next[f.key] = v; }
				});
				if (!mistake && !next[fields[0].key]) { mistake = fields[0].label + ' is needed.'; }
				if (!mistake) {
					list.forEach(function (other, j) {
						if (j !== index && (other[fields[0].key] || '').toLowerCase() === next[fields[0].key].toLowerCase()) {
							mistake = 'There is already one named ' + next[fields[0].key] + '.';
						}
					});
				}
				if (mistake) { bad.textContent = mistake; bad.hidden = false; return; }
				if (index >= 0) { list[index] = next; } else { list.push(next); }
				close();
				changed();
			});
			var first = inputs[fields[0].key];
			if (first && first.focus) { first.focus(); }
		}

		add.addEventListener('click', function () { open(-1); });
		render();
		return wrap;
	}

	// A dialog with the file browser. It shows the servers folder of the data store, and the path chosen in it, such as
	// tls/server.p12, is what the setting holds (the administration makes it the file the servers are given). A file
	// chosen in one of the server's folders named for importing is copied there first.
	// With findJava it shows the server's disk instead, to find a Java program, and the full path is taken.
	function browseForFile(title, input, findJava) {
		api('GET', findJava ? 'browse?for=java' : 'browse').then(function (r) {
			var roots = (r.data && r.data.roots) || [];
			var backdrop = make('div', null, 'backdrop');
			var modal = make('div', null, 'modal wide');
			var header = make('header');
			header.appendChild(make('h2', title));
			var x = make('button', '\u00d7', 'x');
			x.type = 'button';
			header.appendChild(x);
			var body = make('div', null, 'body');
			var host = make('div', null, 'fileBrowser');
			body.appendChild(host);
			var footer = make('footer');
			var message = make('span', '', 'error');
			message.setAttribute('role', 'alert');
			var close = make('button', 'Close');
			close.type = 'button';
			footer.appendChild(message);
			footer.appendChild(close);
			modal.appendChild(header);
			modal.appendChild(body);
			modal.appendChild(footer);
			backdrop.appendChild(modal);
			document.body.appendChild(backdrop);
			function done() { backdrop.remove(); }
			x.addEventListener('click', done);
			close.addEventListener('click', done);
			// a file of the server's own folders is copied into the data store, and the setting holds the copy
			function importFile(folder, inside, replace) {
				message.textContent = '';
				api('POST', 'import', { folder: folder, path: inside, replace: replace }).then(function (r) {
					if (r.status === 200) {
						input.value = r.data.path;
						input.dispatchEvent(new Event('change'));
						done();
					} else if (r.data && r.data.exists) {
						if (window.confirm(r.data.message + ' Replace it?')) { importFile(folder, inside, true); }
					} else {
						message.textContent = (r.data && r.data.message) || 'The file could not be imported.';
					}
				}, function () { message.textContent = 'The file could not be imported.'; });
			}
			ParleyFilesViewer.mount(host, {
				api: 'files/api/',
				pick: function (rootName, path) {
					var inside = String(path).replace(/^\/+/, '');
					var root = roots.filter(function (x) { return x.name === rootName; })[0];
					if (findJava) {
						if (!root || !root.path) { message.textContent = 'Choose from a Java folder.'; return; }
						var sep = root.path.indexOf('\\') >= 0 ? '\\' : '/';
						input.value = root.path.replace(/[\/\\]$/, '') + sep + inside.split('/').join(sep);
					} else if (rootName === 'Files') {
						input.value = inside;
					} else {
						importFile(rootName, inside, false);
						return;
					}
					input.dispatchEvent(new Event('change'));
					done();
				}
			});
		}, function () { flash('The file browser could not be opened.'); });
	}

	function settingsForm(settings, values, opts) {
		opts = opts || {};
		var inherited = opts.inherited || {};
		var root = make('div', null, 'settingsForm');
		var fields = {};

		function widthOf(type) {
			if (type === 'whole_number' || type === 'time_span' || type === 'true_false' || type === 'choice') { return 'short'; }
			if (type === 'list' || type === 'records') { return 'wide'; }
			return 'medium';
		}

		function field(s) {
			// how wide the field is follows the kind of setting: a number or a choice needs little room, a path more
			var wrap = make('div', null, 'setting ' + widthOf(s.type));
			var id = 'f-' + s.key;
			var label = make('label', s.label);
			label.setAttribute('for', id);
			if (s.required) { label.appendChild(make('span', '*', 'req')); }
			var head = make('div', null, 'settingHead');
			head.appendChild(label);
			wrap.appendChild(head);
			var own = values[s.key];
			var inh = inherited[s.key];
			var global = !!opts.inheritedFrom && opts.inheritedFrom[s.key] === 'global';
			var shown = own !== undefined ? own : (inh !== undefined ? inh : (opts.shared ? '' : s['default']));
			var input;
			if (s.type === 'records' && !opts.shared && s.fields && s.fields.length) {
				// the value the form saves is kept in a hidden field; the table changes it
				input = make('input');
				input.type = 'hidden';
				input.value = shown;
				wrap.appendChild(recordsWidget(s, input, shown));
			} else if (s.type === 'true_false') {
				input = make('select');
				if (opts.shared) { input.appendChild(new Option('(not set)', '')); }
				['true', 'false'].forEach(function (w) { input.appendChild(new Option(w, w)); });
				input.value = opts.shared && shown === '' ? '' : (String(shown).toLowerCase() === 'true' ? 'true' : 'false');
			} else if (s.type === 'choice' && s.allowed) {
				input = make('select');
				if (opts.shared || (!s.required && !s['default'])) { input.appendChild(new Option(opts.shared ? '(not set)' : '', '')); }
				s.allowed.forEach(function (w) { input.appendChild(new Option(w, w)); });
				input.value = shown;
			} else {
				input = make('input');
				input.type = 'text';
				input.autocomplete = 'off';
				input.value = shown;
				// an empty field of a group's form, or the global one, holds nothing: it says so, as a list does
				if (opts.shared) { input.placeholder = s['default'] !== '' ? '(not set; default ' + s['default'] + ')' : '(not set)'; }
				if (s.type === 'whole_number') { input.setAttribute('inputmode', 'numeric'); }
			}
			input.id = id;
			if (s.type === 'file_path' && typeof ParleyFilesViewer !== 'undefined') {
				// a file is chosen (or uploaded) in the file browser, which shows the servers folder of the data store
				var row = make('div', null, 'row');
				row.appendChild(input);
				var browse = make('button', 'Browse\u2026');
				browse.type = 'button';
				browse.addEventListener('click', function () { browseForFile('Choose ' + s.label.toLowerCase(), input); });
				row.appendChild(browse);
				wrap.appendChild(row);
			} else {
				wrap.appendChild(input);
			}
			var help = [];
			if (s.description) { help.push(s.description); }
			if (s.type === 'time_span') { help.push('A time such as 30s, 5m or 2h' + (s.unit ? '; a bare number is ' + s.unit : '') + '.'); }
			if (s.type === 'file_path') { help.push('A path inside the servers folder of the data store, such as tls/server.p12. Use Browse to choose or upload the file, or to import one from the server.'); }
			if (s.type === 'secret') { help.push('A reference to a stored credential, not the password itself.'); }
			if (s.min !== undefined || s.max !== undefined) {
				help.push(s.min !== undefined && s.max !== undefined ? 'Allowed: ' + s.min + ' to ' + s.max + '.'
					: s.min !== undefined ? 'At least ' + s.min + '.' : 'At most ' + s.max + '.');
			}
			if (s['default'] !== '') { help.push('Default: ' + s['default']); }
			if (opts.shared && s.appliesTo) {
				help.push(opts.global
					? 'Applies to every server, in a group or not. A group\u2019s value, or a server\u2019s own, wins.'
					: 'Applies to: ' + s.appliesTo.join(', ') + '. A server\u2019s own value wins.');
			}
			if (help.length) { wrap.appendChild(make('p', help.join(' '), 'help')); }
			if (!opts.shared) { showOrigin(s, input, head, wrap, own, inh, global); }
			var bad = make('p', '', 'field-problem');
			bad.hidden = true;
			wrap.appendChild(bad);
			fields[s.key] = { input: input, bad: bad, setting: s };
			return wrap;
		}

		// On a server's form: says whether a value is the server's own or comes from its group (or the global settings),
		// and lets an own value be given up for that one. A server keeps no copy of a value equal to the one it is given.
		function showOrigin(s, input, head, wrap, own, inh, global) {
			var tag = make('span', '', 'origin');
			head.appendChild(tag);
			var given = inh;
			if (given !== undefined && s.type === 'true_false') { given = String(given).toLowerCase() === 'true' ? 'true' : 'false'; }
			var other = null;
			var use = null;
			if (given !== undefined) {
				other = make('p', (global ? 'The global settings say ' : 'The group ' + opts.groupName + ' says ') + given + '.', 'help');
				use = make('button', global ? 'Use global value' : 'Use group value', 'useGiven');
				use.type = 'button';
				use.addEventListener('click', function () {
					input.value = given;
					input.dispatchEvent(new Event('replaced'));
					update();
				});
				other.appendChild(document.createTextNode(' '));
				other.appendChild(use);
				wrap.appendChild(other);
			}
			function update() {
				var v = input.value.trim();
				var mine = given !== undefined ? v !== '' && v !== given : v !== '' && (v !== s['default'] || own !== undefined);
				var fromGiven = !mine && given !== undefined;
				tag.textContent = mine ? 'Set on this server' : (fromGiven ? (global ? 'From global settings' : 'From group ' + opts.groupName) : '');
				tag.className = 'origin' + (mine ? ' own' : '');
				tag.hidden = !tag.textContent;
				if (other) { other.hidden = !mine; }
			}
			input.addEventListener('input', update);
			input.addEventListener('change', update);
			update();
		}

		var basic = settings.filter(function (s) { return !s.advanced; });
		var advanced = settings.filter(function (s) { return s.advanced; });
		function endsWith(key, end) { return key === end || key.slice(-(end.length + 1)) === '.' + end; }

		// what a TLS setting is on the screen now: the value typed, else the group's or the global one, else the default
		function onScreen(end) {
			var found = '';
			Object.keys(fields).forEach(function (k) {
				if (!endsWith(k, end)) { return; }
				var v = fields[k].input.value.trim();
				if (v === '' && inherited[k] !== undefined) { v = String(inherited[k]); }
				if (v === '' && !opts.shared) { v = fields[k].setting['default'] || ''; }
				found = v;
			});
			return found;
		}

		// the button that opens the key store with what is on the screen and says what it found; nothing is saved
		function keyStoreCheck() {
			var box = make('div', null, 'keyStoreCheck');
			var button = make('button', 'Check the key store');
			button.type = 'button';
			var result = make('div', null, 'checkResult');
			result.hidden = true;
			button.addEventListener('click', function () {
				result.hidden = false;
				result.className = 'checkResult';
				result.textContent = 'Checking\u2026';
				api('POST', 'tls/check', { keyStore: onScreen('keyStoreName'), password: onScreen('keyStorePassword'), type: onScreen('keyStoreType') })
					.then(function (resp) {
						var r = resp.data;
						result.textContent = '';
						if (resp.status !== 200 || !r) {
							result.className = 'checkResult bad';
							result.textContent = (r && r.message) || 'The check could not be made.';
							return;
						}
						var ok = r.found && r.opened && !r.problem;
						result.className = 'checkResult ' + (ok ? 'ok' : 'bad');
						result.appendChild(make('p', ok ? 'The key store opens with that password.' : r.problem));
						(r.certificates || []).forEach(function (c) {
							var line = c.alias + ': ' + c.subject + (c.notAfter ? ', good until ' + c.notAfter : '');
							if (c.notAfter) {
								line += c.daysLeft < 0 ? ' (expired ' + (-c.daysLeft) + ' days ago)' : ' (' + c.daysLeft + ' days left)';
							}
							if (!c.privateKey) { line += ', no private key'; }
							result.appendChild(make('p', line, 'certificate' + (c.daysLeft < 0 || c.daysLeft < 30 ? ' soon' : '')));
						});
					}, function () {
						result.className = 'checkResult bad';
						result.textContent = 'The check could not be made.';
					});
			});
			box.appendChild(button);
			box.appendChild(result);
			return box;
		}

		// a check box and the advanced settings it shows and hides; ticked to begin with when one of them has been set
		function addAdvanced(parent, list) {
			var toggle = make('label', null, 'advancedToggle');
			var box = make('input');
			box.type = 'checkbox';
			toggle.appendChild(box);
			toggle.appendChild(document.createTextNode(' Show the advanced settings (' + list.length + ')'));
			var part = make('div', null, 'advancedPart');
			list.forEach(function (s) { part.appendChild(field(s)); });
			box.checked = list.some(function (s) {
				return (values[s.key] !== undefined && values[s.key] !== s['default']) || inherited[s.key] !== undefined;
			});
			part.hidden = !box.checked;
			part.toggle = box;
			box.addEventListener('change', function () { part.hidden = !box.checked; });
			parent.appendChild(toggle);
			parent.appendChild(part);
		}

		// settings that say they belong to a group are shown under its heading, the groups in the order they first appear;
		// a group has one box, with its advanced settings after the others
		function addAll(parent, list) {
			var order = [];
			list.forEach(function (s) {
				var name = s.section || '';
				if (order.indexOf(name) < 0) { order.push(name); }
			});
			order.sort(function (a, b) { return (a === '') - (b === ''); });
			order.forEach(function (name) {
				// a section is a box under its heading, closed until the heading is pressed; settings that name no section are
				// not boxed
				var into = name !== '' ? make('details', null, 'settingBox') : parent;
				if (name !== '') { into.appendChild(make('summary', name, 'settingSection')); }
				var members = list.filter(function (s) { return (s.section || '') === name; });
				var usual = members.filter(function (s) { return !s.advanced; });
				var more = members.filter(function (s) { return s.advanced; });
				usual.forEach(function (s) { into.appendChild(field(s)); });
				if (more.length) { addAdvanced(into, more); }
				if (name === 'TLS' && members.some(function (s) { return endsWith(s.key, 'keyStoreName'); })) {
					into.appendChild(keyStoreCheck());
				}
				if (into !== parent) { parent.appendChild(into); }
			});
		}
		// the boxes with usual settings come first
		addAll(root, basic.concat(advanced));
		if (!settings.length) { root.appendChild(make('p', 'This server has no settings.', 'note')); }

		return {
			element: root,
			// every setting that has a value, by full name
			collect: function () {
				var out = {};
				Object.keys(fields).forEach(function (k) {
					var v = fields[k].input.value.trim();
					if (v !== '') { out[k] = v; }
				});
				return out;
			},
			// a setting that must have a value and has none (a group may give it): marked, and the form is not sent;
			// true when something is missing
			missing: function () {
				var list = [];
				Object.keys(fields).forEach(function (k) {
					var f = fields[k];
					if (opts.shared || !f.setting.required || f.input.value.trim() !== '' || inherited[f.setting.key] !== undefined) { return; }
					list.push({ key: k, message: f.setting.label + ' is required.' });
				});
				if (list.length) { this.problems(list); }
				return list.length > 0;
			},
			// show what is wrong, by setting; returns the problems that were not about a setting on the form
			problems: function (list) {
				Object.keys(fields).forEach(function (k) {
					fields[k].bad.hidden = true;
					fields[k].input.classList.remove('bad');
				});
				var rest = [];
				var first = null;
				(list || []).forEach(function (p) {
					var f = fields[p.key];
					if (!f) { rest.push(p); return; }
					f.bad.textContent = p.message;
					f.bad.hidden = false;
					f.input.classList.add('bad');
					var part = f.input.closest('.advancedPart');
					if (part) {
						part.hidden = false;
						part.toggle.checked = true;
					}
					// a closed box with something wrong in it is opened
					if (f.input.closest('details')) { f.input.closest('details').open = true; }
					if (!first) { first = f.input; }
				});
				if (first) { first.focus(); }
				return rest;
			}
		};
	}

	// what a group says about each setting of a server, by the server's full names
	function inheritedFor(settings, shared) {
		var out = {};
		settings.forEach(function (s) {
			if (shared && shared[s.name] !== undefined && shared[s.name] !== '') { out[s.key] = shared[s.name]; }
		});
		return out;
	}

	// The group choice, with a way to make a group and to rename the chosen one without leaving the page. A group is
	// made or renamed at once; which group a server is in is kept when the server is.
	function groupSelect(selected) {
		var wrap = make('div', null, 'setting');
		var label = make('label', 'Group');
		label.setAttribute('for', 'groupSel');
		var row = make('div', null, 'groupRow');
		var select = make('select');
		select.id = 'groupSel';
		var add = make('button', 'New group\u2026');
		add.type = 'button';
		var rename = make('button', 'Rename\u2026');
		rename.type = 'button';
		row.appendChild(select);
		row.appendChild(add);
		row.appendChild(rename);
		var edit = make('div', null, 'groupRow');
		edit.hidden = true;
		var name = make('input');
		name.type = 'text';
		name.autocomplete = 'off';
		name.setAttribute('aria-label', 'Group name');
		var ok = make('button', 'Add');
		ok.type = 'button';
		var cancel = make('button', 'Cancel');
		cancel.type = 'button';
		edit.appendChild(name);
		edit.appendChild(ok);
		edit.appendChild(cancel);
		var bad = make('p', '', 'field-problem');
		bad.hidden = true;
		var mode = '';

		function fill(chosen) {
			select.textContent = '';
			select.appendChild(new Option('No group', ''));
			groups.forEach(function (g) { select.appendChild(new Option(g.name, g.id)); });
			select.value = chosen || '';
			if (select.value !== (chosen || '')) { select.value = ''; }
			rename.disabled = !select.value;
		}
		function open(m) {
			mode = m;
			bad.hidden = true;
			edit.hidden = false;
			ok.textContent = m === 'add' ? 'Add' : 'Save';
			name.value = m === 'add' ? '' : select.options[select.selectedIndex].text;
			name.focus();
			name.select();
		}
		function close() { mode = ''; edit.hidden = true; bad.hidden = true; }
		function done() {
			var text = name.value.trim();
			if (!text) { bad.textContent = 'A group needs a name.'; bad.hidden = false; return; }
			var request = mode === 'add'
				? api('POST', 'groups', { name: text })
				: api('PUT', 'groups/' + encodeURIComponent(select.value), { name: text });
			request.then(function (r) {
				if (r.status !== 201 && r.status !== 200) {
					bad.textContent = r.data && r.data.problems ? describeProblems(r.data.problems) : plain(r.status);
					bad.hidden = false;
					return;
				}
				var chosen = r.data.id;
				return loadGroups().then(function () { fill(chosen); close(); });
			}).catch(function (e) { bad.textContent = e.message; bad.hidden = false; });
		}
		add.addEventListener('click', function () { open('add'); });
		rename.addEventListener('click', function () { if (select.value) { open('rename'); } });
		ok.addEventListener('click', done);
		cancel.addEventListener('click', close);
		name.addEventListener('keydown', function (e) {
			if (e.key === 'Enter') { e.preventDefault(); done(); }
			if (e.key === 'Escape') { close(); }
		});
		select.addEventListener('change', function () { rename.disabled = !select.value; if (mode === 'rename') { close(); } });
		fill(selected);
		wrap.appendChild(label);
		wrap.appendChild(row);
		wrap.appendChild(edit);
		wrap.appendChild(bad);
		wrap.appendChild(make('p', 'A group\u2019s servers share the settings given to the group. A new or renamed group is saved at once; which group a server is in is saved with the server.', 'help'));
		return { element: wrap, value: function () { return select.value; } };
	}

	// The VM name of a server: one of those created on the Java page, or none.
	function vmInput(selected) {
		var wrap = make('div', null, 'setting');
		var label = make('label', 'VM name');
		label.setAttribute('for', 'vmName');
		var input = make('select');
		input.id = 'vmName';
		input.appendChild(new Option('None', ''));
		// (the server's own is there before the others are read, so that saving keeps it)
		if (selected) { input.appendChild(new Option(selected, selected)); }
		input.value = selected || '';
		api('GET', 'java').then(function (r) {
			((r.data && r.data.vms) || []).forEach(function (v) {
				if (v.name !== selected) { input.appendChild(new Option(v.name, v.name)); }
			});
		});
		var bad = make('p', '', 'field-problem');
		bad.hidden = true;
		wrap.appendChild(label);
		wrap.appendChild(input);
		wrap.appendChild(bad);
		wrap.appendChild(make('p', 'Servers with the same VM name run together in a separate Java virtual machine. None runs it in the process that runs the servers. Create VM names on the Java page. A running server moves when it is restarted.', 'help'));
		return { element: wrap, value: function () { return input.value; }, bad: bad };
	}

	function loadGroups() {
		return api('GET', 'groups').then(function (r) { groups = r.status === 200 ? r.data.groups : []; });
	}

	function describeProblems(list) {
		return list.map(function (p) { return p.key + ' ' + p.message; }).join('; ');
	}

	// ---------------------------------------------------------------- the dashboard

	// A box is a group with its servers, or one server that is in no group. Its buttons act on every server in it that the
	// action fits.
	var dashboardTimer = null;
	var dashboardBusy = false;
	var dashboardReading = null; // the refresh under way, if one is
	var dashboardAgain = false;  // something changed while it was under way, so read once more
	var dashboardShown = '';   // what is drawn, so that nothing is redrawn while nothing changes
	var dashboardMembers = []; // every installed server, as last read
	var adminRequests = { requests: [], hidden: [] }; // what the running servers hand over, as last read
	var showHidden = false;

	function isRunning(s) { return s.state === 'RUNNING'; }
	function isOn(s) { return s.on !== false; } // one the process does not have yet is on

	// which of a box's servers an action is for
	var FITS = {
		start: function (s) { return isOn(s) && !isRunning(s); },
		stop: isRunning,
		restart: isRunning,
		off: isOn,
		on: function (s) { return !isOn(s); }
	};

	function dashboard() {
		show('dashboard');
		dashboardShown = '';
		$('boxes').textContent = '';
		$('adminRequests').hidden = true;
		showHidden = false;
		$('runningCount').textContent = '';
		$('startAll').disabled = true;
		$('stopAll').disabled = true;
		loadDashboard();
		dashboardTimer = window.setInterval(function () { if (!dashboardBusy && !dashboardReading) { loadDashboard(); } }, 5000);
	}

	function leaveDashboard() {
		if (dashboardTimer !== null) { window.clearInterval(dashboardTimer); }
		dashboardTimer = null;
	}

	// One refresh at a time. A call made while one is under way, after a change, is answered by one more when it ends.
	function loadDashboard() {
		if (dashboardReading) {
			dashboardAgain = true;
			return dashboardReading;
		}
		dashboardReading = readDashboard().then(function () {
			dashboardReading = null;
			if (dashboardAgain) {
				dashboardAgain = false;
				return loadDashboard();
			}
		});
		return dashboardReading;
	}

	function readDashboard() {
		return loadGroups().then(function () { return Promise.all([api('GET', 'setups'), api('GET', 'requests')]); }).then(function (answers) {
			var r = answers[0];
			if ($('dashboard').hidden) { return; }
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || plain(r.status)); }
			var asked = answers[1].status === 200 ? answers[1].data : { requests: [], hidden: [] };
			var now = JSON.stringify([groups.map(function (g) { return [g.id, g.name]; }), r.data.setups, asked]);
			if (now === dashboardShown) { return; }
			dashboardShown = now;
			dashboardMembers = r.data.setups;
			adminRequests = asked;
			drawDashboard();
		}).catch(function (e) { problem('The dashboard could not be read: ' + e.message); });
	}

	// ---------------------------------------------------------------- admin requests

	function drawRequests() {
		var list = $('requestList');
		var hiddenList = $('hiddenList');
		var toggle = $('hiddenToggle');
		var count = adminRequests.hidden.length;
		list.textContent = '';
		hiddenList.textContent = '';
		$('adminRequests').hidden = !adminRequests.requests.length && !count;
		adminRequests.requests.forEach(function (q) { list.appendChild(requestBox(q, false)); });
		adminRequests.hidden.forEach(function (q) { hiddenList.appendChild(requestBox(q, true)); });
		if (!count) { showHidden = false; }
		toggle.hidden = !count;
		toggle.textContent = count + ' hidden' + (showHidden ? ' \u25b4' : ' \u25be');
		toggle.setAttribute('aria-expanded', String(showHidden));
		hiddenList.hidden = !showHidden;
	}

	function requestBox(q, hidden) {
		var box = make('div', null, 'request');
		box.appendChild(make('p', q.summary || q.label, 'summary'));
		box.appendChild(make('p', 'From ' + q.fromName, 'facts'));
		var able = q.consumers || [];
		var actions = make('p', null, 'actions');
		function button(text, run) {
			var b = make('button', text);
			b.type = 'button';
			b.addEventListener('click', function () { b.disabled = true; run(); });
			actions.appendChild(b);
		}
		if (!q.details) {
			if (!able.length) { box.appendChild(make('p', 'No running server can do this, so it is for you to do.', 'note')); }
		} else if (able.length) {
			var more = make('details');
			more.appendChild(make('summary', 'Details'));
			more.appendChild(make('pre', q.details));
			box.appendChild(more);
		} else {
			box.appendChild(make('p', 'No running server can do this. Do it yourself with these details:', 'note'));
			box.appendChild(make('pre', q.details));
		}
		if (q.added) {
			box.appendChild(make('p', 'Added to ' + q.added.to + ' ' + when(q.added.at) + '. Waiting for ' + q.fromName
				+ ' to see that it is done. That can take a while.', 'note added'));
		}
		if (able.length) {
			var choice = null;
			if (able.length > 1) {
				choice = make('select');
				choice.setAttribute('aria-label', 'Which server');
				able.forEach(function (c) {
					var option = make('option', c.name);
					option.value = c.id;
					choice.appendChild(option);
				});
				actions.appendChild(choice);
			}
			button(q.added ? 'Add again' : 'Add', function () { sendRequest('add', q, choice ? choice.value : able[0].id); });
		} else if (q.details && navigator.clipboard) {
			button('Copy details', function () {
				navigator.clipboard.writeText(q.details).then(function () { flash('Copied.'); dashboardShown = ''; loadDashboard(); });
			});
		}
		button(hidden ? 'Show again' : 'Hide', function () { sendRequest(hidden ? 'unhide' : 'hide', q); });
		box.appendChild(actions);
		return box;
	}

	/** "at 12:45 PM", with the date when it was not today */
	function when(millis) {
		var d = new Date(millis);
		var time = d.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
		return d.toDateString() === new Date().toDateString() ? 'at ' + time
			: 'on ' + d.toLocaleDateString([], { month: 'short', day: 'numeric' }) + ' at ' + time;
	}

	function sendRequest(what, q, consumer) {
		flash('');
		problem('');
		var body = { from: q.from, id: q.id };
		if (consumer) { body.consumer = consumer; }
		api('POST', 'requests/' + what, body).then(function (r) {
			var d = r.data || {};
			if (r.status !== 200) {
				problem(d.message || plain(r.status));
			} else if (what === 'add') {
				flash('Sent to ' + d.consumer + '.');
			}
			dashboardShown = '';
			return loadDashboard();
		}).catch(function (e) { problem(e.message); });
	}

	function drawDashboard() {
		drawRequests();
		var box = $('boxes');
		box.textContent = '';
		var all = dashboardMembers;
		$('runningCount').textContent = all.filter(isRunning).length + ' of ' + plural(all.length, 'server') + ' running';
		$('startAll').disabled = dashboardBusy || !all.some(FITS.start);
		$('stopAll').disabled = dashboardBusy || !all.some(FITS.stop);
		groups.forEach(function (g) {
			var members = all.filter(function (s) { return s.group === g.id; });
			box.appendChild(dashboardBox(g.name, 'Group', '#/group/' + encodeURIComponent(g.id), members));
		});
		all.filter(function (s) { return !s.group; }).forEach(function (s) {
			box.appendChild(dashboardBox(s.name, labelOf(s.kind), '#/setup/' + encodeURIComponent(s.id), [s]));
		});
		if (!box.firstChild) { box.appendChild(make('p', 'Nothing is installed yet.', 'note')); }
	}

	function stateBadge(s) {
		var words = { RUNNING: 'Running', STOPPED: 'Stopped', OFF: 'Off', FAILED: 'Failed' };
		var style = { RUNNING: ' ok', FAILED: ' bad' };
		var text = !isOn(s) && !isRunning(s) ? 'Off' : (words[s.state] || s.state || 'Not sent yet');
		return make('span', text, 'badge' + (style[s.state] || ''));
	}

	function dashboardBox(title, about, href, members) {
		var isGroup = about === 'Group';
		var failed = members.some(function (s) { return s.state === 'FAILED'; });
		var running = members.length > 0 && members.every(isRunning);
		var box = make('div', null, 'box' + (failed ? ' failed' : running ? ' running' : ''));
		var head = make('h3');
		var link = make('a', title);
		link.href = href;
		head.appendChild(link);
		// the server's settings, or for a group the ones its servers share
		var settings = make('a', 'Settings', 'btn');
		settings.href = href;
		var top = make('div', null, 'boxHead');
		top.appendChild(head);
		top.appendChild(settings);
		if (members.length) {
			var log = make('a', 'Logs', 'btn');
			log.href = '#/logs/' + members.map(function (s) { return encodeURIComponent(s.id); }).join(',');
			top.appendChild(log);
		}
		box.appendChild(top);
		box.appendChild(make('p', isGroup ? 'Group, ' + plural(members.length, 'server') : about, 'about'));
		if (!members.length) { box.appendChild(make('p', 'No server is in this group.', 'note')); }
		var list = make('ul');
		members.forEach(function (s) {
			var item = make('li');
			var line = make('div', null, 'member');
			if (isGroup) {
				var a = make('a', s.name, 'memberName');
				a.href = '#/setup/' + encodeURIComponent(s.id);
				line.appendChild(a);
			}
			line.appendChild(stateBadge(s));
			if (s.restartNeeded) { line.appendChild(make('span', 'Restart needed', 'badge warn')); }
			item.appendChild(line);
			var facts = [];
			if (s.ports && s.ports.length) { facts.push('Ports ' + portsText(s.ports)); }
			if (s.vm) { facts.push('VM ' + s.vm); }
			if (isRunning(s)) { facts.push(plural(s.connections, 'connection')); }
			if (facts.length) { item.appendChild(make('div', facts.join(' \u00b7 '), 'facts')); }
			if (s.error) { item.appendChild(make('div', s.error, 'err')); }
			list.appendChild(item);
		});
		box.appendChild(list);
		var actions = make('p', null, 'actions');
		function button(text, what) {
			var b = make('button', text);
			b.type = 'button';
			b.disabled = dashboardBusy || !members.some(FITS[what]);
			b.addEventListener('click', function () { actOn(title, members, what); });
			actions.appendChild(b);
		}
		button('Start', 'start');
		button('Stop', 'stop');
		button('Restart', 'restart');
		if (members.some(FITS.on)) { button('Turn on', 'on'); }
		if (!members.length || members.some(FITS.off)) { button('Turn off', 'off'); }
		box.appendChild(actions);
		return box;
	}

	// what is sent for one server: turning off stops it first, turning on starts it
	function stepsFor(s, what) {
		if (what === 'off') { return isRunning(s) ? ['stop', 'off'] : ['off']; }
		if (what === 'on') { return ['on', 'start']; }
		return [what];
	}

	// one server after another; one that can't be done is reported and the others go on
	function actOn(title, members, what) {
		var chosen = members.filter(FITS[what]);
		var clients = chosen.reduce(function (n, s) { return n + (isRunning(s) ? s.connections : 0); }, 0);
		var asks = { stop: 'Stop ', restart: 'Restart ', off: 'Turn off ' }; // the actions that disconnect clients
		if (asks[what] && clients > 0 && !window.confirm(asks[what] + title + '? '
				+ plural(clients, 'client') + (clients === 1 ? ' is' : ' are') + ' connected and will be disconnected.')) { return; }
		flash('');
		problem('');
		var errors = [];
		dashboardBusy = true;
		drawDashboard();
		var work = Promise.resolve();
		chosen.forEach(function (s) {
			var steps = stepsFor(s, what);
			work = work.then(function () {
				return steps.reduce(function (before, step) {
					return before.then(function (ok) {
						if (!ok) { return false; }
						return api('POST', 'setups/' + encodeURIComponent(s.id) + '/' + step).then(function (r) {
							if (r.status === 200) { return true; }
							var d = r.data || {};
							errors.push(s.name + ': ' + (d.message || (d.problems ? describeProblems(d.problems) : plain(r.status))));
							return false;
						});
					});
				}, Promise.resolve(true));
			});
		});
		work.catch(function (e) { errors.push(e.message); }).then(function () {
			dashboardBusy = false;
			dashboardShown = '';
			if ($('dashboard').hidden) { return null; }
			return loadDashboard().then(function () { if (errors.length) { problem(errors.join('; ')); } });
		});
	}

	// ---------------------------------------------------------------- what is installed

	// "1 server", "3 servers"
	function plural(n, word) { return (n || 0) + ' ' + word + (n === 1 ? '' : 's'); }

	// "6667, 6668 (TLS)": every port a server listens on
	function portsText(ports) {
		return (ports || []).map(function (p) { return p.port + (p.secure ? ' (TLS)' : ''); }).join(', ');
	}

	function home() {
		show('home');
		var box = $('installed');
		box.textContent = '';
		var gbox = $('groups');
		gbox.textContent = '';
		loadGroups().then(function () {
			if (!groups.length) { gbox.appendChild(make('p', 'There are no groups.', 'note')); return; }
			var gt = make('table', null, 'list');
			var gh = make('tr');
			['Name', 'Servers', ''].forEach(function (h) { gh.appendChild(make('th', h)); });
			gt.appendChild(gh);
			groups.forEach(function (g) {
				var row = make('tr');
				row.appendChild(make('td', g.name));
				row.appendChild(make('td', plural(g.members, 'server') + ', ' + plural(g.ports, 'port')));
				var cell = make('td');
				var open = make('a', 'Shared settings', 'button');
				open.href = '#/group/' + encodeURIComponent(g.id);
				cell.appendChild(open);
				row.appendChild(cell);
				gt.appendChild(row);
			});
			gbox.appendChild(gt);
		});
		api('GET', 'setups').then(function (r) {
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || plain(r.status)); }
			$('location').textContent = r.data.location ? 'What is installed is kept in ' + r.data.location : '';
			if (!r.data.setups.length) {
				box.appendChild(make('p', 'Nothing is installed yet.', 'note'));
				return;
			}
			var table = make('table', null, 'list');
			var head = make('tr');
			['Name', 'Server', 'Group', 'VM name', 'Ports', 'State', ''].forEach(function (h) { head.appendChild(make('th', h)); });
			table.appendChild(head);
			r.data.setups.forEach(function (s) {
				var row = make('tr');
				row.appendChild(make('td', s.name));
				row.appendChild(make('td', labelOf(s.kind)));
				row.appendChild(make('td', s.groupName));
				row.appendChild(make('td', s.vm || ''));
				row.appendChild(make('td', portsText(s.ports)));
				row.appendChild(make('td', stateText(s)));
				var cell = make('td');
				var open = make('a', 'Settings', 'button');
				open.href = '#/setup/' + encodeURIComponent(s.id);
				cell.appendChild(open);
				row.appendChild(cell);
				table.appendChild(row);
			});
			box.appendChild(table);
		}).catch(function (e) { problem('What is installed could not be read: ' + e.message); });
	}

	// ---------------------------------------------------------------- installing: four steps

	function install() {
		wizard = { step: 1, id: '', detail: null, name: '', group: '', groupName: '', groupValues: {}, values: {}, form: null, groupPick: null, vm: '', vmPick: null };
		loadGroups();
		show('wizard');
		wizardShow();
	}

	function wizardShow() {
		problem(signedIn ? '' : 'Sign in to the process that runs the servers first: it says which servers can be installed.');
		var ol = $('steps');
		ol.textContent = '';
		STEPS.forEach(function (label, i) {
			var li = make('li', (i + 1) + '. ' + label);
			if (i + 1 === wizard.step) { li.className = 'here'; }
			ol.appendChild(li);
		});
		[1, 2, 3, 4].forEach(function (n) { $('step' + n).hidden = n !== wizard.step; });
		$('back').hidden = wizard.step === 1;
		$('next').textContent = wizard.step === 4 ? 'Install' : 'Next';
		$('next').disabled = wizard.step === 1 && !$('server').value;
		$('nameProblem').hidden = true;
		if (wizard.step === 2) {
			$('name').value = wizard.name;
			$('name').focus();
			var choice = $('groupChoice');
			choice.textContent = '';
			wizard.groupPick = groupSelect(wizard.group);
			choice.appendChild(wizard.groupPick.element);
			wizard.vmPick = vmInput(wizard.vm);
			$('vmChoice').textContent = '';
			$('vmChoice').appendChild(wizard.vmPick.element);
		}
		if (wizard.step === 3) { settingsStep(); }
		if (wizard.step === 4) { review(); }
	}

	// Fills in the values the server suggests (its usual ports, say), once, where neither the group nor the global settings
	// give one. One removed from the form stays removed; one filled in gives way to a group chosen afterwards.
	function suggest() {
		wizard.detail.settings.forEach(function (s) {
			if (!s.suggested) { return; }
			var given = wizard.allValues[s.name] !== undefined && wizard.allValues[s.name] !== '';
			if (given) {
				if (wizard.filled[s.key] && wizard.values[s.key] === s.suggested) {
					delete wizard.values[s.key];
					delete wizard.filled[s.key];
				}
			} else if (!wizard.filled[s.key] && wizard.values[s.key] === undefined) {
				wizard.values[s.key] = s.suggested;
				wizard.filled[s.key] = true;
			}
		});
	}

	// the settings step shows what the chosen group gives, so the group's values are read first
	function settingsStep() {
		var shown = wizard.step;
		var load = wizard.group
			? api('GET', 'groups/' + encodeURIComponent(wizard.group)).then(function (r) {
				wizard.groupValues = r.status === 200 ? r.data.values : {};
				wizard.groupName = r.status === 200 ? r.data.name : '';
			})
			: Promise.resolve().then(function () { wizard.groupValues = {}; wizard.groupName = ''; });
		// every server also gets the global settings, under its group's
		load = load.then(function () { return api('GET', 'global'); }).then(function (r) {
			var global = r.status === 200 ? r.data.values : {};
			wizard.inheritedFrom = {};
			wizard.detail.settings.forEach(function (s) {
				var inGroup = wizard.groupValues[s.name] !== undefined && wizard.groupValues[s.name] !== '';
				if (!inGroup && global[s.name] !== undefined && global[s.name] !== '') { wizard.inheritedFrom[s.key] = 'global'; }
			});
			wizard.allValues = Object.assign({}, global);
			Object.keys(wizard.groupValues).forEach(function (k) {
				if (wizard.groupValues[k] !== '') { wizard.allValues[k] = wizard.groupValues[k]; }
			});
		});
		load.then(function () {
			if (wizard.step !== shown) { return; }
			suggest();
			var box = $('installSettings');
			box.textContent = '';
			wizard.form = settingsForm(wizard.detail.settings, wizard.values, {
				inherited: inheritedFor(wizard.detail.settings, wizard.allValues), groupName: wizard.groupName,
				inheritedFrom: wizard.inheritedFrom });
			box.appendChild(wizard.form.element);
			var check = make('button', 'Check these settings');
			check.type = 'button';
			check.addEventListener('click', function () {
				if (wizard.form.missing()) { problem('Some settings are required; they are marked.'); return; }
				wizard.values = wizard.form.collect();
				check.disabled = true;
				api('POST', 'servers/' + encodeURIComponent(wizard.id) + '/check', { group: wizard.group, settings: wizard.values }).then(function (r) {
					check.disabled = false;
					var rest = wizard.form.problems(r.data && r.data.problems);
					if (rest.length) { problem(describeProblems(rest)); }
					else if (!r.data.problems.length) { flash('These settings can be used.'); setTimeout(function () { flash(''); }, 3000); }
				});
			});
			box.appendChild(make('p', null, 'actions')).appendChild(check);
		});
	}

	function review() {
		var box = $('review');
		box.textContent = '';
		box.appendChild(make('h2', 'Ready to install'));
		var dl = make('dl', null, 'summary');
		dl.appendChild(make('dt', 'Server'));
		dl.appendChild(make('dd', wizard.detail.label));
		dl.appendChild(make('dt', 'Name'));
		dl.appendChild(make('dd', wizard.name));
		dl.appendChild(make('dt', 'Group'));
		dl.appendChild(make('dd', wizard.groupName || 'None'));
		dl.appendChild(make('dt', 'VM name'));
		dl.appendChild(make('dd', wizard.vm || 'None: it runs in the process that runs the servers'));
		var settings = wizard.detail.settings;
		var given = inheritedFor(settings, wizard.allValues || wizard.groupValues);
		var changed = settings.filter(function (s) {
			var v = wizard.values[s.key];
			return v !== undefined && v !== (given[s.key] !== undefined ? given[s.key] : s['default']);
		});
		dl.appendChild(make('dt', wizard.group ? 'Settings that are not the default, the global or the group\u2019s' : 'Settings that are not the default or the global ones'));
		if (!changed.length) { dl.appendChild(make('dd', 'None: it uses the server’s defaults.')); }
		changed.forEach(function (s) { dl.appendChild(make('dd', s.label + ' (' + s.key + '): ' + wizard.values[s.key])); });
		box.appendChild(dl);
		box.appendChild(make('p', 'Installing keeps these settings and sends them to the process that runs the servers. The server is not started: start it from its page once it is installed.', 'note'));
	}

	function next() {
		if (wizard.step === 1) {
			var id = $('server').value;
			if (!id) { return; }
			if (id === wizard.id && wizard.detail) { wizard.step = 2; wizardShow(); return; }
			$('next').disabled = true;
			api('GET', 'servers/' + encodeURIComponent(id)).then(function (r) {
				if (r.status !== 200) { throw new Error((r.data && r.data.message) || plain(r.status)); }
				wizard.id = id;
				wizard.detail = r.data;
				wizard.name = r.data.label;
				wizard.values = {};
				wizard.filled = {};
				wizard.step = 2;
				wizardShow();
			}).catch(function (e) { problem('That server could not be described: ' + e.message); $('next').disabled = false; });
		} else if (wizard.step === 2) {
			var name = $('name').value.trim();
			if (!name) {
				$('nameProblem').textContent = 'A name is needed.';
				$('nameProblem').hidden = false;
				return;
			}
			wizard.name = name;
			wizard.group = wizard.groupPick ? wizard.groupPick.value() : '';
			wizard.vm = wizard.vmPick ? wizard.vmPick.value() : '';
			if (wizard.vm && !/^[A-Za-z0-9_-]{1,50}$/.test(wizard.vm)) {
				wizard.vmPick.bad.textContent = 'The VM name is letters, digits, - and _.';
				wizard.vmPick.bad.hidden = false;
				return;
			}
			wizard.step = 3;
			wizardShow();
		} else if (wizard.step === 3) {
			if (wizard.form.missing()) { problem('Some settings are required; they are marked.'); return; }
			wizard.values = wizard.form.collect();
			wizard.step = 4;
			wizardShow();
		} else {
			$('next').disabled = true;
			api('POST', 'setups', { kind: wizard.id, name: wizard.name, group: wizard.group, vm: wizard.vm, settings: wizard.values }).then(function (r) {
				if (r.status === 201) {
					location.hash = '#/setup/' + encodeURIComponent(r.data.id);
					flash(wizard.name + ' is installed. It is not started yet.');
				} else if (r.status === 422) {
					var badName = (r.data.problems || []).filter(function (p) { return p.key === 'name'; })[0];
					if (badName) {
						// the name is chosen on the second step, so that is where it is put right
						wizard.step = 2;
						wizardShow();
						$('nameProblem').textContent = 'The name ' + badName.message + '.';
						$('nameProblem').hidden = false;
						$('next').disabled = false;
						return;
					}
					wizard.step = 3;
					wizardShow();
					var rest = wizard.form.problems(r.data.problems);
					problem(rest.length ? describeProblems(rest) : 'Some settings can’t be used; they are marked.');
				} else {
					throw new Error((r.data && r.data.message) || (plain(r.status)));
				}
				$('next').disabled = false;
			}).catch(function (e) { problem('It could not be installed: ' + e.message); $('next').disabled = false; });
		}
	}

	function back() {
		if (wizard.step === 3) { wizard.values = wizard.form.collect(); }
		if (wizard.step > 1) { wizard.step--; wizardShow(); }
	}

	// ---------------------------------------------------------------- one installed server

	function setup(id) {
		show('setup');
		current = null;
		$('setupForm').textContent = '';
		loadGroups().then(function () { return api('GET', 'setups/' + encodeURIComponent(id)); }).then(function (r) {
			if (r.status === 404) { goHome('That server no longer exists. It may have been deleted.'); return; }
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || plain(r.status)); }
			var s = r.data;
			$('setupTitle').textContent = s.name;
			showState(s);
			var box = $('setupForm');
			var nameLabel = make('label', 'Name');
			nameLabel.setAttribute('for', 'setupName');
			var name = make('input');
			name.type = 'text';
			name.id = 'setupName';
			name.value = s.name;
			var nameBad = make('p', '', 'field-problem');
			nameBad.hidden = true;
			var nameWrap = make('div', null, 'setting');
			nameWrap.appendChild(nameLabel);
			nameWrap.appendChild(name);
			nameWrap.appendChild(nameBad);
			box.appendChild(nameWrap);
			if (!s.server) {
				box.appendChild(make('p', (s.unavailable || ('The process that runs the servers has no ' + s.kind)) + ', so the settings can’t be shown or changed.', 'problem'));
				$('save').disabled = true;
				current = { id: id, name: name, nameBad: nameBad, form: null, pick: null, vm: null, state: s.state };
				return;
			}
			$('save').disabled = false;
			var pick = groupSelect(s.group ? s.group.id : '');
			box.appendChild(pick.element);
			var vm = vmInput(s.vm);
			box.appendChild(vm.element);
			var form = settingsForm(s.server.settings, s.values, {
				inherited: s.inherited, groupName: s.group ? s.group.name : '', inheritedFrom: s.inheritedFrom });
			box.appendChild(form.element);
			current = { id: id, name: name, nameBad: nameBad, form: form, pick: pick, vm: vm, state: s.state };
		}).catch(function (e) { problem('That server could not be read: ' + e.message); });
	}

	// ---- the page a server supplies for itself (GET api/setups/<id>/web/page.js): nothing here knows what is on it ----

	function pageFileUrl(id, name) {
		return new URL('api/setups/' + encodeURIComponent(id) + '/web/' + name, document.baseURI).href;
	}

	// offer the page of a running server that has one
	function offerPage(id, running) {
		var box = $('setupPage');
		box.hidden = true;
		box.setAttribute('data-id', id);
		if (!running) { return; }
		fetch(pageFileUrl(id, 'page.js')).then(function (r) {
			if (r.status !== 200 || box.getAttribute('data-id') !== id) { return; }
			$('setupPageLink').href = '#/page/' + encodeURIComponent(id);
			box.hidden = false;
		}).catch(function () { /* none is offered */ });
	}

	// stops listening to the server page on view
	var closeServerPage = null;

	function leaveServerPage() {
		if (closeServerPage) { closeServerPage(); closeServerPage = null; }
		$('serverPageBody').textContent = '';
	}

	// this application's style rules, for the frame of a server's page, which can't load them itself
	function lookRules(sheets) {
		var all = '';
		Array.prototype.forEach.call(sheets, function (sheet) {
			try {
				Array.prototype.forEach.call(sheet.cssRules, function (rule) {
					all += rule.styleSheet ? lookRules([rule.styleSheet]) : rule.cssText + '\n';
				});
			} catch (e) { /* a sheet from elsewhere can't be read */ }
		});
		return all;
	}

	function currentTheme() { return document.documentElement.getAttribute('data-theme') || ''; }

	/*
	 * A server's page is someone else's code, so it runs in a sandboxed frame with an origin of its own: it can't reach
	 * this application, its sign-in or the network. All it can do is have a request passed on to its own server, as the
	 * person signed in.
	 */
	function frameServerPage(id, script, styles) {
		var frame = make('iframe');
		frame.className = 'server-page';
		frame.title = 'The server\u2019s own page';
		frame.setAttribute('sandbox', 'allow-scripts allow-forms allow-modals');
		var runner = new URL('js/page-frame.js', document.baseURI).href;
		var policy = 'default-src \'none\'; script-src ' + runner + ' blob:; style-src \'unsafe-inline\'; img-src data:; '
			+ 'form-action \'none\'; base-uri \'none\'';
		var loads = 0;

		function send(message) {
			// the frame's origin is its own, which has no name to send to
			if (frame.contentWindow) { frame.contentWindow.postMessage(message, '*'); }
		}
		function answer(m) {
			api('POST', 'setups/' + encodeURIComponent(id) + '/web', { method: String(m.method), path: String(m.path), body: m.body }).then(function (r) {
				if (r.status === 200) { send({ parley: 'reply', n: m.n, data: r.data }); }
				else { send({ parley: 'reply', n: m.n, error: (r.data && r.data.message) || plain(r.status) }); }
			}).catch(function () { send({ parley: 'reply', n: m.n, error: plain(0) }); });
		}
		function listen(event) {
			if (event.source !== frame.contentWindow || !event.data) { return; }
			var m = event.data;
			if (m.parley === 'ready') { send({ parley: 'page', script: script, styles: styles, look: lookRules(document.styleSheets), theme: currentTheme() }); }
			else if (m.parley === 'call') { answer(m); }
			else if (m.parley === 'failed') { problem('That server\u2019s page could not be opened: ' + String(m.message)); }
		}
		var themes = new MutationObserver(function () { send({ parley: 'theme', theme: currentTheme() }); });
		function close() {
			window.removeEventListener('message', listen);
			themes.disconnect();
		}
		window.addEventListener('message', listen);
		themes.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
		// a second load means the page sent the frame somewhere else: whatever is there is not listened to
		frame.addEventListener('load', function () {
			loads += 1;
			if (loads > 1) { close(); frame.remove(); problem('That server\u2019s page was closed: it tried to leave its frame\u2019s document.'); }
		});
		frame.srcdoc = '<!DOCTYPE html><html><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="' + policy + '">'
			+ '</head><body><script src="' + runner + '"><\/script></body></html>';
		$('serverPageBody').appendChild(frame);
		return close;
	}

	function serverPage(id) {
		show('serverPage');
		leaveServerPage();
		$('serverPageTitle').textContent = '';
		$('serverPageBack').href = '#/setup/' + encodeURIComponent(id);
		api('GET', 'setups/' + encodeURIComponent(id)).then(function (r) {
			if (r.status === 200) { $('serverPageTitle').textContent = r.data.name; }
		}).catch(function () { /* the page is shown without its title */ });
		// a newer visit, or leaving, makes this one's files of no use
		var wanted = true;
		closeServerPage = function () { wanted = false; };
		function file(name) {
			return fetch(pageFileUrl(id, name)).then(function (r) { return r.ok ? r.text() : null; });
		}
		Promise.all([file('page.js'), file('page.css')]).then(function (files) {
			if (!wanted) { return; }
			if (files[0] === null) { throw new Error('no page'); }
			closeServerPage = frameServerPage(id, files[0], files[1] || '');
		}).catch(function () { problem('That server\u2019s page could not be opened. The server must be running.'); });
	}

	// the state of the installed server on view, its ports, and the buttons that fit its state
	function showState(s) {
		var st = s.state;
		var line = labelOf(s.kind);
		var box = $('setupListeners');
		box.textContent = '';
		$('setupControls').hidden = !st;
		offerPage(s.id, !!st && st.state === 'RUNNING');
		if (!st) {
			line += ' \u2014 ' + (signedIn ? 'the process that runs the servers does not have it yet; Start or Save sends it.' : 'its state is not known until you sign in to the process that runs the servers.');
			$('setupState').textContent = line;
			if (signedIn) { $('setupControls').hidden = false; $('stop').disabled = true; $('restart').disabled = true; $('turn').disabled = true; $('start').disabled = false; }
			return;
		}
		var words = { RUNNING: 'Running', STOPPED: 'Stopped', OFF: 'Off', FAILED: 'Failed' };
		line += ' \u2014 ' + (words[st.state] || st.state);
		if (st.state === 'RUNNING') { line += ', ' + st.connections + ' connection' + (st.connections === 1 ? '' : 's'); }
		if (st.error) { line += ': ' + st.error; }
		if (st.restartNeeded) { line += '. The settings saved since it started apply when it is restarted.'; }
		$('setupState').textContent = line;
		var running = st.state === 'RUNNING';
		$('start').disabled = running || st.state === 'OFF';
		$('stop').disabled = !running;
		$('restart').disabled = !running;
		$('turn').disabled = false;
		$('turn').textContent = st.on ? 'Turn off' : 'Turn on';
		if (running && st.listeners.length) {
			var t = make('table', null, 'list');
			var head = make('tr');
			['Port', 'Address', 'Secure', 'Connections', ''].forEach(function (x) { head.appendChild(make('th', x)); });
			t.appendChild(head);
			st.listeners.forEach(function (l) {
				var row = make('tr');
				row.appendChild(make('td', l.name + ' \u2014 ' + l.port));
				row.appendChild(make('td', l.address || 'all'));
				row.appendChild(make('td', l.secure ? 'yes' : 'no'));
				row.appendChild(make('td', l.connections + (l.maxConnections > 0 ? ' of ' + l.maxConnections : '')));
				row.appendChild(make('td', l.open ? '' : 'not open'));
				t.appendChild(row);
			});
			box.appendChild(t);
		}
	}

	function control(what) {
		if (!current) { return; }
		flash('');
		problem('');
		api('POST', 'setups/' + encodeURIComponent(current.id) + '/' + what).then(function (r) {
			if (r.status === 200 || r.status === 409) {
				if (r.status === 409) { problem(r.data.message); }
				// shown again, from what the process says now
				var again = current.id;
				setup(again);
				if (r.status === 200) { flash('Done.'); }
				return;
			}
			throw new Error((r.data && r.data.message) || (plain(r.status)));
		}).catch(function (e) { problem('It could not be done: ' + e.message); });
	}

	function save() {
		if (!current) { return; }
		flash('');
		problem('');
		current.nameBad.hidden = true;
		current.vm.bad.hidden = true;
		var form = current.form;
		if (form.missing()) { problem('Some settings are required; they are marked.'); return; }
		$('save').disabled = true;
		api('PUT', 'setups/' + encodeURIComponent(current.id), { name: current.name.value, group: current.pick.value(), vm: current.vm.value(), settings: form.collect() }).then(function (r) {
			$('save').disabled = false;
			if (r.status === 200) {
				form.problems([]);
				var again = current.id;
				// shown again, so that what the group gives is what is on the page
				setup(again);
				flash('Saved.');
			} else if (r.status === 422) {
				var rest = form.problems(r.data.problems);
				rest.forEach(function (p) {
					if (p.key === 'name') { current.nameBad.textContent = p.message; current.nameBad.hidden = false; }
					if (p.key === 'vm') { current.vm.bad.textContent = p.message; current.vm.bad.hidden = false; }
				});
				problem('Some settings can’t be used; they are marked.');
			} else {
				throw new Error((r.data && r.data.message) || (plain(r.status)));
			}
		}).catch(function (e) { problem('It could not be saved: ' + e.message); $('save').disabled = false; });
	}

	// ---------------------------------------------------------------- one group

	var currentGroup = null;

	function group(id) {
		show('groupPage');
		currentGroup = null;
		$('groupForm').textContent = '';
		api('GET', 'groups/' + encodeURIComponent(id)).then(function (r) {
			if (r.status === 404) { goHome('That group no longer exists. It may have been deleted.'); return; }
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || plain(r.status)); }
			var g = r.data;
			$('groupTitle').textContent = g.name;
			var box = $('groupForm');
			var nameWrap = make('div', null, 'setting');
			var nameLabel = make('label', 'Name');
			nameLabel.setAttribute('for', 'groupName');
			var name = make('input');
			name.type = 'text';
			name.id = 'groupName';
			name.value = g.name;
			var nameBad = make('p', '', 'field-problem');
			nameBad.hidden = true;
			nameWrap.appendChild(nameLabel);
			nameWrap.appendChild(name);
			nameWrap.appendChild(nameBad);
			box.appendChild(nameWrap);
			box.appendChild(make('h3', 'Servers in this group'));
			if (!g.members.length) {
				box.appendChild(make('p', 'No server is in this group yet. Choose the group when installing a server, or on a server\u2019s own page; then the settings its servers have can be shared here.', 'note'));
			} else {
				var ul = make('ul');
				g.members.forEach(function (m) {
					var li = make('li');
					var a = make('a', m.name);
					a.href = '#/setup/' + encodeURIComponent(m.id);
					li.appendChild(a);
					li.appendChild(document.createTextNode(' (' + labelOf(m.kind) + ')'));
					ul.appendChild(li);
				});
				box.appendChild(ul);
				box.appendChild(make('h3', 'Shared settings'));
				box.appendChild(make('p', 'A setting given here is used by each server in the group that has it, unless that server has a value of its own.', 'note'));
			}
			var form = settingsForm(g.settings, g.values, { shared: true });
			box.appendChild(form.element);
			$('saveGroup').disabled = false;
			currentGroup = { id: id, name: name, nameBad: nameBad, form: form };
		}).catch(function (e) { problem('That group could not be read: ' + e.message); });
	}

	// ---------------------------------------------------------------- the settings every server has

	var currentGlobal = null;

	function globalPage() {
		show('globalPage');
		currentGlobal = null;
		$('globalForm').textContent = '';
		$('saveGlobal').disabled = true;
		api('GET', 'global').then(function (r) {
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || plain(r.status)); }
			$('globalNote').textContent = 'A setting given here is used by every installed server (' + plural(r.data.servers, 'server') +
				' now), unless its group or the server itself has a value of its own. A setting that is one value for each server, such as a port, is not here.';
			var form = settingsForm(r.data.settings, r.data.values, { shared: true, global: true });
			$('globalForm').appendChild(form.element);
			$('saveGlobal').disabled = false;
			currentGlobal = { form: form };
		}).catch(function (e) { problem('The global settings could not be read: ' + e.message); });
	}

	function saveGlobal() {
		if (!currentGlobal) { return; }
		flash('');
		problem('');
		var form = currentGlobal.form;
		$('saveGlobal').disabled = true;
		api('PUT', 'global', { settings: form.collect() }).then(function (r) {
			$('saveGlobal').disabled = false;
			if (r.status === 200) {
				globalPage();
				flash('Saved.');
			} else if (r.status === 422) {
				var rest = form.problems(r.data.problems);
				if (rest.length) { problem(describeProblems(rest)); } else { problem('Some settings can\u2019t be used; they are marked.'); }
			} else {
				throw new Error((r.data && r.data.message) || (plain(r.status)));
			}
		}).catch(function (e) { problem('It could not be saved: ' + e.message); $('saveGlobal').disabled = false; });
	}

	function saveGroup() {
		if (!currentGroup) { return; }
		flash('');
		problem('');
		currentGroup.nameBad.hidden = true;
		var form = currentGroup.form;
		$('saveGroup').disabled = true;
		api('PUT', 'groups/' + encodeURIComponent(currentGroup.id), { name: currentGroup.name.value, settings: form.collect() }).then(function (r) {
			$('saveGroup').disabled = false;
			if (r.status === 200) {
				var again = currentGroup.id;
				group(again);
				flash('Saved.');
			} else if (r.status === 422) {
				var rest = form.problems(r.data.problems);
				rest.forEach(function (p) {
					if (p.key === 'name') { currentGroup.nameBad.textContent = p.message; currentGroup.nameBad.hidden = false; }
					else { problem(describeProblems(rest)); }
				});
				if (!rest.length) { problem('Some settings can\u2019t be used; they are marked.'); }
			} else {
				throw new Error((r.data && r.data.message) || (plain(r.status)));
			}
		}).catch(function (e) { problem('It could not be saved: ' + e.message); $('saveGroup').disabled = false; });
	}

	function deleteSetup() {
		if (!current) { return; }
		var name = current.name.value || 'this server';
		if (!window.confirm('Delete ' + name + '? Its settings are removed and this can\u2019t be undone.')) { return; }
		flash('');
		problem('');
		api('DELETE', 'setups/' + encodeURIComponent(current.id)).then(function (r) {
			if (r.status === 409) { problem(r.data.message); return; }
			if (r.status !== 204) { throw new Error((r.data && r.data.message) || (plain(r.status))); }
			goHome(name + ' is deleted.');
		}).catch(function (e) { problem('It could not be deleted: ' + e.message); });
	}

	function deleteGroup() {
		if (!currentGroup) { return; }
		var name = currentGroup.name.value || 'this group';
		if (!window.confirm('Delete the group ' + name + '? Its shared settings are removed and this can\u2019t be undone.')) { return; }
		flash('');
		problem('');
		api('DELETE', 'groups/' + encodeURIComponent(currentGroup.id)).then(function (r) {
			if (r.status === 409) { problem(r.data.message + '. Move or delete them first.'); return; }
			if (r.status !== 204) { throw new Error((r.data && r.data.message) || plain(r.status)); }
			goHome('The group ' + name + ' is deleted.');
		}).catch(function (e) { problem('It could not be deleted: ' + e.message); });
	}

	function addGroup() {
		var name = $('newGroup').value.trim();
		if (!name) { problem('A group needs a name.'); return; }
		api('POST', 'groups', { name: name }).then(function (r) {
			if (r.status === 422 && r.data && r.data.problems) { problem('The group could not be made: ' + describeProblems(r.data.problems)); return; }
			if (r.status !== 201) { throw new Error((r.data && r.data.message) || plain(r.status)); }
			$('newGroup').value = '';
			location.hash = '#/group/' + encodeURIComponent(r.data.id);
		}).catch(function (e) { problem('The group could not be made: ' + e.message); });
	}

	// ---------------------------------------------------------------- which Java the separate virtual machines use

	// one box: the shared settings (name '') or one VM name's
	function javaBox(data, name, vm) {
		var shared = name === '';
		var box = make('div', null, 'settingBox javaBox');
		box.appendChild(make('h3', shared ? 'Every VM name' : 'VM name ' + name));
		if (vm) { box.appendChild(make('p', (vm.running ? 'Running now' : 'Not running') + (vm.servers.length ? '. Used by ' + vm.servers.join(', ') : '. No server uses it'), 'note')); }
		var id = 'java-' + (name || 'shared');

		var javaWrap = make('div', null, 'setting');
		var javaLabel = make('label', 'Java');
		javaLabel.setAttribute('for', id);
		var row = make('div', null, 'groupRow');
		var java = make('input');
		java.type = 'text';
		java.id = id;
		java.autocomplete = 'off';
		java.value = shared ? data.java : vm.java;
		java.placeholder = shared ? data.managerJava : (data.java || data.managerJava);
		var browse = make('button', 'Browse\u2026');
		browse.type = 'button';
		browse.addEventListener('click', function () { browseForFile('Choose a java program', java, true); });
		var check = make('button', 'Check');
		check.type = 'button';
		var said = make('p', '', 'note');
		var javaBad = make('p', '', 'field-problem');
		javaBad.hidden = true;
		check.addEventListener('click', function () {
			javaBad.hidden = true;
			said.textContent = '';
			if (!java.value.trim()) { said.textContent = 'Empty: ' + java.placeholder + ' is used.'; return; }
			check.disabled = true;
			api('POST', 'java/check', { java: java.value.trim() }).then(function (r) {
				check.disabled = false;
				if (r.status !== 200) { throw new Error((r.data && r.data.message) || plain(r.status)); }
				if (r.data.ok) { said.textContent = r.data.message; } else { javaBad.textContent = r.data.message; javaBad.hidden = false; }
			}).catch(function (e) { check.disabled = false; problem('It could not be checked: ' + e.message); });
		});
		row.appendChild(java);
		row.appendChild(browse);
		row.appendChild(check);
		var pick = make('select');
		pick.id = id + '-found';
		pick.setAttribute('aria-label', 'Java found on the server');
		var choose = make('option', data.found.length ? 'Pick a Java found on the server\u2026' : 'No Java was found on the server');
		choose.value = '';
		pick.appendChild(choose);
		data.found.forEach(function (f) {
			var o = make('option', 'Java ' + f.version + (f.newEnough ? '' : ' (too old)') + ' \u2014 ' + f.program);
			o.value = f.program;
			o.disabled = !f.newEnough;
			pick.appendChild(o);
		});
		// the list shows the one in the box, when it is one of those found
		function showPicked() {
			pick.value = java.value;
			if (pick.selectedIndex < 0) { pick.value = ''; }
		}
		pick.addEventListener('change', function () {
			if (!pick.value) { return; }
			java.value = pick.value;
			said.textContent = '';
			javaBad.hidden = true;
		});
		java.addEventListener('input', showPicked);
		java.addEventListener('change', showPicked);
		showPicked();
		javaWrap.appendChild(javaLabel);
		javaWrap.appendChild(pick);
		javaWrap.appendChild(row);
		javaWrap.appendChild(said);
		javaWrap.appendChild(javaBad);
		javaWrap.appendChild(make('p', 'The java program, in the bin folder of a Java installation under ' + data.javaFolders.join(' or ')
			+ '. Empty uses ' + java.placeholder + '.', 'help'));
		box.appendChild(javaWrap);

		var optionsWrap = make('div', null, 'setting');
		var optionsLabel = make('label', 'Java options');
		optionsLabel.setAttribute('for', id + '-options');
		var options = make('input');
		options.type = 'text';
		options.id = id + '-options';
		options.autocomplete = 'off';
		options.value = shared ? data.options : vm.options;
		var optionsBad = make('p', '', 'field-problem');
		optionsBad.hidden = true;
		optionsWrap.appendChild(optionsLabel);
		optionsWrap.appendChild(options);
		optionsWrap.appendChild(optionsBad);
		optionsWrap.appendChild(make('p', shared ? 'Separated by spaces, such as -Xmx512m'
			: 'Added after the options of every VM name, so an option given in both takes this value.', 'help'));
		box.appendChild(optionsWrap);

		if (vm && vm.command.length) {
			box.appendChild(make('p', 'Command line', 'note'));
			box.appendChild(make('pre', vm.command.join(' '), 'command'));
		}
		var save = make('button', 'Save');
		save.type = 'button';
		save.addEventListener('click', function () {
			flash('');
			problem('');
			javaBad.hidden = true;
			optionsBad.hidden = true;
			save.disabled = true;
			api('PUT', 'java', { vm: name, java: java.value.trim(), options: options.value.trim() }).then(function (r) {
				save.disabled = false;
				if (r.status === 200) { drawJava(r.data); flash('Saved.'); return; }
				if (r.status !== 422) { throw new Error((r.data && r.data.message) || plain(r.status)); }
				r.data.problems.forEach(function (p) {
					var bad = p.key === 'java' ? javaBad : optionsBad;
					bad.textContent = bad.hidden ? p.message : bad.textContent + ' ' + p.message;
					bad.hidden = false;
				});
			}).catch(function (e) { save.disabled = false; problem('It could not be saved: ' + e.message); });
		});
		var actions = box.appendChild(make('p', null, 'actions'));
		actions.appendChild(save);
		if (vm) {
			var remove = make('button', 'Remove', 'danger');
			remove.type = 'button';
			remove.disabled = vm.servers.length > 0;
			remove.addEventListener('click', function () {
				flash('');
				problem('');
				if (!window.confirm('Remove the VM name ' + name + ' and its Java and options?')) { return; }
				remove.disabled = true;
				api('DELETE', 'java/' + encodeURIComponent(name)).then(function (r) {
					if (r.status !== 204) { remove.disabled = false; throw new Error((r.data && r.data.message) || plain(r.status)); }
					javaPage();
					flash('Removed.');
				}).catch(function (e) { problem('It could not be removed: ' + e.message); });
			});
			actions.appendChild(remove);
		}
		return box;
	}

	function drawJava(data) {
		var box = $('javaForm');
		box.textContent = '';
		box.appendChild(javaBox(data, '', null));
		data.vms.forEach(function (vm) { box.appendChild(javaBox(data, vm.name, vm)); });
		if (!data.vms.length) { box.appendChild(make('p', 'No VM name yet. Create one here, then choose it on a server\u2019s page.', 'note')); }
		box.appendChild(newVmName(data));
	}

	// A VM name is created here, then chosen on a server's page
	function newVmName(data) {
		var wrap = make('div', null, 'setting');
		var label = make('label', 'New VM name');
		label.setAttribute('for', 'newVmName');
		var row = make('div', null, 'groupRow');
		var input = make('input');
		input.type = 'text';
		input.id = 'newVmName';
		input.autocomplete = 'off';
		input.maxLength = 50;
		var add = make('button', 'Add');
		add.type = 'button';
		var bad = make('p', '', 'field-problem');
		bad.hidden = true;
		function addName() {
			var name = input.value.trim();
			var used = data.vms.some(function (v) { return v.name === name; });
			bad.textContent = !/^[A-Za-z0-9_-]{1,50}$/.test(name) ? 'The VM name is letters, digits, - and _.'
				: used ? 'That name is already here.' : '';
			bad.hidden = !bad.textContent;
			if (!bad.hidden) { return; }
			add.disabled = true;
			flash('');
			problem('');
			api('PUT', 'java', { vm: name, java: '', options: '' }).then(function (r) {
				add.disabled = false;
				if (r.status !== 200) { throw new Error((r.data && r.data.message) || plain(r.status)); }
				drawJava(r.data);
				flash('Created ' + name + '.');
			}).catch(function (e) { add.disabled = false; problem('It could not be created: ' + e.message); });
		}
		add.addEventListener('click', addName);
		input.addEventListener('keydown', function (e) {
			if (e.key === 'Enter') { e.preventDefault(); addName(); }
		});
		row.appendChild(input);
		row.appendChild(add);
		wrap.appendChild(label);
		wrap.appendChild(row);
		wrap.appendChild(bad);
		return wrap;
	}

	function javaPage() {
		show('javaPage');
		$('javaForm').textContent = '';
		api('GET', 'java').then(function (r) {
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || plain(r.status)); }
			drawJava(r.data);
		}).catch(function (e) { problem('The Java settings could not be read: ' + e.message); });
	}

	// ---------------------------------------------------------------- pages

	// told on the list, after the page that sent a person there is gone (a page that no longer has what it showed, a deleted server)
	var afterGoingHome = '';
	// ---------------------------------------------------------------- the servers' logs

	var LOG_LEVELS = [['', 'As the logging settings say'], ['error', 'Errors only'], ['warn', 'Warnings'], ['info', 'Normal'], ['debug', 'Detailed']];
	var LOG_ROWS = 2000;
	var logView = { timer: null, last: 0, round: 0 }; // round: which page or filter an answer belongs to

	function leaveLogs() {
		window.clearTimeout(logView.timer);
		logView.timer = null;
		logView.round++;
	}

	// ids: the installed servers to start with; none for all
	function logsPage(ids) {
		show('logsPage');
		$('logsNote').textContent = 'Loading\u2026';
		$('logsBody').hidden = true;
		var round = logView.round;
		api('GET', 'logs/status').then(function (r) {
			if (round !== logView.round) { return; }
			var d = r.data || {};
			if (r.status !== 200 || !d.tool) {
				$('logsNote').textContent = d.message || d.problem || plain(r.status);
				return;
			}
			var notes = [];
			if (d.problem) { notes.push(d.problem); }
			if (d.missing) {
				notes.push('Some servers that run in their own Java process are not sending their logs. Stop all the servers that share a VM name, then start them again.');
			}
			$('logsNote').textContent = notes.join(' ');
			$('logsBody').hidden = false;
			fillLogServers(d.servers, ids);
			drawLogLevels(d.servers);
			$('logFiles').textContent = d.files.length ? 'Older lines are in the log files.'
				: 'These lines are not written to a file, so only the newest are kept.';
			drawLogFiles(d.files.length);
			reloadLog();
		}).catch(function (e) { problem('The logs could not be read: ' + e.message); });
	}

	// each log file and its older ones, with a button that saves it
	function drawLogFiles(any) {
		var box = $('logDownloads');
		box.textContent = '';
		if (!any) { return; }
		api('GET', 'logs/files').then(function (r) {
			// (not the log view's round: that one changes with each filter)
			box.textContent = '';
			if (r.status !== 200) {
				box.appendChild(make('p', (r.data && r.data.message) || plain(r.status), 'note'));
				return;
			}
			r.data.forEach(function (f) {
				var row = make('div', null, 'logDownload');
				row.appendChild(make('span', f.path));
				row.appendChild(make('span', logSize(f.size), 'note'));
				var save = make('a', 'Download', 'btn');
				save.href = 'api/logs/file?path=' + encodeURIComponent(f.path);
				save.setAttribute('download', '');
				row.appendChild(save);
				box.appendChild(row);
			});
		}).catch(function (e) { problem('The log files could not be listed: ' + e.message); });
	}

	function logSize(bytes) {
		if (bytes < 1024) { return bytes + ' bytes'; }
		if (bytes < 1024 * 1024) { return Math.round(bytes / 1024) + ' KB'; }
		return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
	}

	function fillLogServers(list, ids) {
		var select = $('logServer');
		select.textContent = '';
		function option(value, text) {
			var o = make('option', text);
			o.value = value;
			select.appendChild(o);
		}
		option('', 'All servers');
		list.forEach(function (s) { option(s.server, s.label); });
		var wanted = list.filter(function (s) { return s.ids.some(function (id) { return ids.indexOf(id) >= 0; }); });
		var value = wanted.map(function (s) { return s.server; }).join(',');
		// a group's card asks for several at once
		if (wanted.length > 1) { option(value, wanted.map(function (s) { return s.label; }).join(', ')); }
		select.value = value;
	}

	function drawLogLevels(list) {
		var box = $('logLevels');
		box.textContent = '';
		list.forEach(function (s) {
			var label = make('label', s.label);
			var select = make('select');
			LOG_LEVELS.forEach(function (l) {
				var o = make('option', l[1]);
				o.value = l[0];
				select.appendChild(o);
			});
			select.value = s.level;
			select.addEventListener('change', function () {
				problem('');
				select.disabled = true;
				api('POST', 'logs/level', { server: s.server, level: select.value }).then(function (r) {
					select.disabled = false;
					if (r.status !== 200) {
						problem((r.data && r.data.message) || plain(r.status));
						return;
					}
					s.level = select.value;
				}).catch(function (e) { select.disabled = false; problem('The level could not be set: ' + e.message); });
			});
			label.appendChild(select);
			box.appendChild(label);
		});
		if (!list.length) { box.appendChild(make('p', 'No installed server writes to this log.', 'note')); }
	}

	// start again from the oldest line kept, with what is chosen now
	function reloadLog() {
		leaveLogs();
		logView.last = 0;
		$('logLines').textContent = '';
		readLog();
	}

	function readLog() {
		var round = logView.round;
		var query = 'logs?after=' + logView.last + '&level=' + encodeURIComponent($('logShow').value)
			+ '&servers=' + encodeURIComponent($('logServer').value) + '&text=' + encodeURIComponent($('logText').value);
		var again = function () { if (round === logView.round) { logView.timer = window.setTimeout(tick, 2000); } };
		api('GET', query).then(function (r) {
			if (round !== logView.round) { return; }
			if (r.status !== 200) {
				problem((r.data && r.data.message) || plain(r.status));
				return;
			}
			// the process was restarted: its numbers start over
			if (r.data.last < logView.last) { reloadLog(); return; }
			showLines(r.data.lines);
			logView.last = r.data.last;
			again();
		}).catch(again);
		function tick() {
			if (round !== logView.round) { return; }
			if ($('logPause').checked) { again(); } else { readLog(); }
		}
	}

	function showLines(lines) {
		var box = $('logLines');
		var atEnd = box.scrollHeight - box.scrollTop - box.clientHeight < 20;
		lines.forEach(function (l) {
			var row = make('div', null, 'logLine ' + l.level);
			var when = new Date(l.time);
			function two(n) { return (n < 10 ? '0' : '') + n; }
			row.appendChild(make('span', two(when.getMonth() + 1) + '-' + two(when.getDate()) + ' ' + two(when.getHours()) + ':' + two(when.getMinutes())
				+ ':' + two(when.getSeconds()), 'logTime'));
			row.appendChild(make('span', l.level, 'logLevel'));
			var text = make('span', l.message, 'logMessage');
			text.title = l.logger + ' [' + l.thread + ']';
			row.appendChild(text);
			if (l.error) { row.appendChild(make('pre', l.error)); }
			box.appendChild(row);
		});
		while (box.childNodes.length > LOG_ROWS) { box.removeChild(box.firstChild); }
		if (!box.firstChild) { box.appendChild(make('p', 'No lines yet.', 'note')); }
		else if (lines.length && box.firstChild.tagName === 'P') { box.removeChild(box.firstChild); }
		if (atEnd) { box.scrollTop = box.scrollHeight; }
	}

	function goHome(message) {
		afterGoingHome = message;
		if (location.hash === '#/' || location.hash === '') { route(); } else { location.hash = '#/'; }
	}

	function route() {
		var told = afterGoingHome;
		afterGoingHome = '';
		var flashed = !$('flash').hidden;
		problem('');
		leaveDashboard();
		leaveLogs();
		if (!signedIn) {
			// nothing to see until someone is signed in
			flash('');
			show('');
			return;
		}
		var parts = location.hash.replace(/^#\/?/, '').split('/');
		// opened with nothing after the address: the dashboard. #/ is the list of installed servers
		if (location.hash === '' || parts[0] === 'dashboard') { flash(''); dashboard(); }
		else if (parts[0] === 'install') { flash(''); install(); }
		else if (parts[0] === 'global') { flash(''); globalPage(); }
		else if (parts[0] === 'java') { flash(''); javaPage(); }
		else if (parts[0] === 'logs') { flash(''); logsPage(parts[1] ? parts[1].split(',').map(decodeURIComponent) : []); }
		else if (parts[0] === 'group' && parts[1]) { flash(''); group(decodeURIComponent(parts[1])); }
		else if (parts[0] === 'page' && parts[1]) { flash(''); serverPage(decodeURIComponent(parts[1])); }
		else if (parts[0] === 'setup' && parts[1]) { if (!flashed) { flash(''); } setup(decodeURIComponent(parts[1])); }
		else { flash(''); home(); }
		if (told) { flash(told); }
	}

	$('server').addEventListener('change', function () {
		var chosen = servers.filter(function (s) { return s.id === $('server').value; })[0];
		$('description').textContent = chosen ? chosen.description : '';
		$('next').disabled = !chosen;
	});
	$('startAll').addEventListener('click', function () { actOn('all servers', dashboardMembers, 'start'); });
	$('hiddenToggle').addEventListener('click', function () { showHidden = !showHidden; drawRequests(); });
	$('stopAll').addEventListener('click', function () { actOn('all servers', dashboardMembers, 'stop'); });
	$('next').addEventListener('click', next);
	$('back').addEventListener('click', back);
	$('save').addEventListener('click', save);
	$('start').addEventListener('click', function () { control('start'); });
	$('stop').addEventListener('click', function () { control('stop'); });
	$('restart').addEventListener('click', function () { control('restart'); });
	$('turn').addEventListener('click', function () { control(current && current.state && current.state.on === false ? 'on' : 'off'); });
	$('signin').addEventListener('click', signIn);
	$('startManager').addEventListener('click', startManager);
	$('signout').addEventListener('click', signOut);
	$('shutdown').addEventListener('click', shutDown);
	$('password').addEventListener('keydown', function (e) { if (e.key === 'Enter') { signIn(); } });
	$('saveGroup').addEventListener('click', saveGroup);
	$('saveGlobal').addEventListener('click', saveGlobal);
	$('deleteSetup').addEventListener('click', deleteSetup);
	$('deleteGroup').addEventListener('click', deleteGroup);
	$('addGroup').addEventListener('click', addGroup);
	$('logServer').addEventListener('change', reloadLog);
	$('logShow').addEventListener('change', reloadLog);
	$('logText').addEventListener('change', reloadLog);
	$('newGroup').addEventListener('keydown', function (e) { if (e.key === 'Enter') { addGroup(); } });
	$('name').addEventListener('keydown', function (e) { if (e.key === 'Enter') { next(); } });
	window.addEventListener('hashchange', route);

	function fillServers() {
		var select = $('server');
		select.textContent = '';
		select.appendChild(new Option(servers.length ? 'Select a server…' : 'No servers are available', ''));
		servers.forEach(function (s) { select.appendChild(new Option(s.label, s.id)); });
		select.disabled = servers.length === 0;
		$('description').textContent = servers.length ? '' : 'The process that runs the servers found no type of server. Its class path needs the jar or project of each server it should offer (for example parley-irc), and it is started again after that.';
	}

	// the theme: swing-widgets' themes, as in Parley Mail Admin (the colors are in app.css)
	var THEMES = ['Gold', 'Dark', 'Light', 'Copper', 'Sage', 'Ocean', 'Slate', 'Plum'];
	var THEME_KEY = 'parley.server.admin.theme';

	function savedTheme() {
		try {
			var t = localStorage.getItem(THEME_KEY);
			return THEMES.indexOf(t) >= 0 ? t : 'Gold';
		} catch (e) {
			return 'Gold';
		}
	}

	function applyTheme(name) {
		document.documentElement.setAttribute('data-theme', name.toLowerCase());
		try { localStorage.setItem(THEME_KEY, name); } catch (e) { /* this browser keeps none */ }
	}

	var themeSelect = $('theme');
	THEMES.forEach(function (t) { themeSelect.appendChild(new Option(t, t)); });
	themeSelect.value = savedTheme();
	applyTheme(themeSelect.value);
	themeSelect.addEventListener('change', function () { applyTheme(themeSelect.value); });

	refreshManager().then(function (ok) { return ok ? loadServers() : null; }).then(route).catch(function (e) {
		$('server').textContent = '';
		$('server').appendChild(new Option('Unavailable', ''));
		problem('The list of servers could not be read: ' + e.message);
		route();
	});
})();
