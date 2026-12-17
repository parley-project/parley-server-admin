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

	function api(method, path, body) {
		var options = { method: method, headers: { 'Accept': 'application/json' } };
		if (body !== undefined) {
			options.headers['Content-Type'] = 'application/json';
			options.body = JSON.stringify(body);
		}
		return fetch('api/' + path, options).then(function (r) {
			return r.text().then(function (text) {
				var data = null;
				try { data = text ? JSON.parse(text) : null; } catch (e) { data = null; }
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
		['home', 'wizard', 'setup', 'groupPage', 'registryPage', 'dataStorePage', 'usersPage'].forEach(function (s) { $(s).hidden = s !== name; });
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
	var firstAdministrator = false; // the process has no administrator: the form makes the first one
	var dataStoreChosen = false;
	var usersChangeable = false;
	var suggestedDataStore = '';
	var registryChosen = true;
	var signedInAs = '';
	var primaryAdmin = false; // the signed-in user is an administrator of the primary domain: only such a user changes the registry or the data store
	var currentDataStore = '';
	var startedBy = ''; // 'system' (a service) or 'admin' (this page started it)
	var managerFolder = ''; // where the process keeps its files, inside the data store
	var canStart = false; // nothing answers, and this page may start the process

	// shows who is signed in to the process, or why not; true when the servers can be used
	function refreshManager() {
		return api('GET', 'manager').then(function (r) {
			signedIn = !!(r.data && r.data.signedIn);
			firstAdministrator = !signedIn && !!(r.data && r.data.firstAdministrator);
			dataStoreChosen = signedIn && !!(r.data && r.data.dataStoreChosen);
			usersChangeable = signedIn && !!(r.data && r.data.usersChangeable);
			suggestedDataStore = (r.data && r.data.suggestedDataStore) || '';
			registryChosen = !signedIn || !!(r.data && r.data.registryChosen);
			signedInAs = (r.data && r.data.signedInAs) || '';
			primaryAdmin = signedIn && !!(r.data && r.data.primaryDomainAdministrator);
			currentDataStore = (r.data && r.data.dataStore) || '';
			startedBy = (r.data && r.data.startedBy) || '';
			managerFolder = (r.data && r.data.managerFolder) || '';
			canStart = !signedIn && !!(r.data && r.data.reachable === false && r.data.canStart);
			$('startManager').hidden = !canStart;
			$('adminLinks').hidden = !(primaryAdmin && registryChosen && dataStoreChosen);
			$('manager').hidden = false;
			$('signinForm').hidden = signedIn;
			$('signedIn').hidden = !signedIn;
			$('password2Row').hidden = !firstAdministrator;
			$('password').autocomplete = firstAdministrator ? 'new-password' : 'current-password';
			$('usersLink').hidden = !usersChangeable;
			$('managerNote').textContent = signedIn
				? 'Signed in to the process that runs the servers' + (startedBy === 'admin' ? ' (started by this page).' : startedBy === 'system' ? ' (started by the system).' : '.')
				: r.data && r.data.reachable === false
					? (r.data.startProblem ? r.data.startProblem + ' ' : '') + (r.data.canStart
						? 'The process that runs the servers is not running. Start it, then sign in.'
						: 'The process that runs the servers is not running. A system service starts it on this machine: start that service, then sign in.')
				: firstAdministrator
					? 'There is no administrator yet. Choose the name and password of the first one. The name is name@domain, such as admin@example.com: the domain becomes the primary domain, whose administrators alone may later change where the users and the installed servers are kept. You are signed in as soon as it is made.'
					: (r.data && r.data.message) || 'The process that runs the servers could not be asked.';
			if (r.data && (r.data.status === 503 || r.data.reachable === false)) {
				// nothing to sign in to until it answers: the button tries again
				$('signin').textContent = 'Try again';
			} else {
				$('signin').textContent = firstAdministrator ? 'Make the administrator' : 'Sign in';
			}
			return signedIn;
		});
	}

	function loadServers() {
		return api('GET', 'servers').then(function (r) {
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || ('The server answered ' + r.status)); }
			servers = r.data.servers;
			fillServers();
		});
	}

	function signIn() {
		problem('');
		if (firstAdministrator) {
			if (!$('user').value.trim() || !$('password').value) {
				problem('The first administrator needs a name and a password.');
				return;
			}
			if ($('password').value !== $('password2').value) {
				problem('The two passwords are not the same.');
				return;
			}
		}
		var path = firstAdministrator ? 'manager/first-administrator' : 'manager/signin';
		api('POST', path, { user: $('user').value, password: $('password').value }).then(function (r) {
			$('password').value = '';
			$('password2').value = '';
			if (r.status !== 200) {
				return refreshManager().then(function () {
					$('managerNote').textContent = (r.data && r.data.message) || ('The server answered ' + r.status);
				});
			}
			return refreshManager().then(function (ok) { return ok && registryChosen && dataStoreChosen ? loadServers() : null; }).then(route);
		}).catch(function (e) { problem('Signing in failed: ' + e.message); });
	}

	function startManager() {
		problem('');
		$('startManager').disabled = true;
		api('POST', 'manager/start').then(function (r) {
			$('startManager').disabled = false;
			if (r.status !== 200) { problem((r.data && r.data.message) || ('The server answered ' + r.status)); return null; }
			return refreshManager().then(route);
		}).catch(function (e) { $('startManager').disabled = false; problem('The process could not be started: ' + e.message); });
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

	function settingsForm(settings, values, opts) {
		opts = opts || {};
		var inherited = opts.inherited || {};
		var root = make('div');
		var fields = {};
		var advancedBox = make('div');

		function field(s) {
			var wrap = make('div', null, 'setting');
			var id = 'f-' + s.key;
			var label = make('label', s.label);
			label.setAttribute('for', id);
			if (s.required) { label.appendChild(make('span', '*', 'req')); }
			wrap.appendChild(label);
			var own = values[s.key];
			var inh = inherited[s.key];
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
				if (opts.shared) { input.appendChild(new Option('(not shared)', '')); }
				['true', 'false'].forEach(function (w) { input.appendChild(new Option(w, w)); });
				input.value = opts.shared && shown === '' ? '' : (String(shown).toLowerCase() === 'true' ? 'true' : 'false');
			} else if (s.type === 'choice' && s.allowed) {
				input = make('select');
				if (opts.shared || (!s.required && !s['default'])) { input.appendChild(new Option(opts.shared ? '(not shared)' : '', '')); }
				s.allowed.forEach(function (w) { input.appendChild(new Option(w, w)); });
				input.value = shown;
			} else {
				input = make('input');
				input.type = 'text';
				input.autocomplete = 'off';
				input.value = shown;
				if (opts.shared && s['default'] !== '') { input.placeholder = s['default']; }
				if (s.type === 'whole_number') { input.setAttribute('inputmode', 'numeric'); }
			}
			input.id = id;
			wrap.appendChild(input);
			var help = [];
			if (s.description) { help.push(s.description); }
			if (s.type === 'time_span') { help.push('A time such as 30s, 5m or 2h' + (s.unit ? '; a bare number is ' + s.unit : '') + '.'); }
			if (s.type === 'secret') { help.push('A reference to a stored credential, not the password itself.'); }
			if (s.min !== undefined || s.max !== undefined) {
				help.push('Allowed: ' + (s.min !== undefined ? s.min : '') + ' to ' + (s.max !== undefined ? s.max : '') + '.');
			}
			if (s['default'] !== '') { help.push('Default: ' + s['default']); }
			if (opts.shared && s.appliesTo) { help.push('Applies to: ' + s.appliesTo.join(', ') + '. A server\u2019s own value wins.'); }
			if (inh !== undefined) {
				help.push(own !== undefined && own !== inh
					? 'Set here; the group ' + opts.groupName + ' says ' + inh + '.'
					: 'From the group ' + opts.groupName + '.');
			}
			if (help.length) { wrap.appendChild(make('p', help.join(' '), 'help')); }
			var bad = make('p', '', 'field-problem');
			bad.hidden = true;
			wrap.appendChild(bad);
			fields[s.key] = { input: input, bad: bad, setting: s };
			return wrap;
		}

		var basic = settings.filter(function (s) { return !s.advanced; });
		var advanced = settings.filter(function (s) { return s.advanced; });
		basic.forEach(function (s) { root.appendChild(field(s)); });
		if (advanced.length) {
			var toggle = make('label', null, 'advancedToggle');
			var box = make('input');
			box.type = 'checkbox';
			toggle.appendChild(box);
			toggle.appendChild(document.createTextNode(' Show the advanced settings (' + advanced.length + '). The defaults suit nearly everyone.'));
			advanced.forEach(function (s) { advancedBox.appendChild(field(s)); });
			var changed = advanced.some(function (s) {
				return (values[s.key] !== undefined && values[s.key] !== s['default']) || inherited[s.key] !== undefined;
			});
			box.checked = changed;
			advancedBox.hidden = !box.checked;
			box.addEventListener('change', function () { advancedBox.hidden = !box.checked; });
			root.appendChild(toggle);
			root.appendChild(advancedBox);
		}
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
					if (f.input.closest('div[hidden]')) { f.input.closest('div[hidden]').hidden = false; }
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
					bad.textContent = r.data && r.data.problems ? describeProblems(r.data.problems) : 'The server answered ' + r.status;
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

	function loadGroups() {
		return api('GET', 'groups').then(function (r) { groups = r.status === 200 ? r.data.groups : []; });
	}

	function describeProblems(list) {
		return list.map(function (p) { return p.key + ' ' + p.message; }).join('; ');
	}

	// ---------------------------------------------------------------- what is installed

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
				row.appendChild(make('td', String(g.members)));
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
			if (r.status !== 200) { throw new Error('The server answered ' + r.status); }
			$('location').textContent = r.data.location ? 'What is installed is kept in ' + r.data.location : '';
			if (!r.data.setups.length) {
				box.appendChild(make('p', 'Nothing is installed yet.', 'note'));
				return;
			}
			var table = make('table', null, 'list');
			var head = make('tr');
			['Name', 'Server', 'Group', 'State', ''].forEach(function (h) { head.appendChild(make('th', h)); });
			table.appendChild(head);
			r.data.setups.forEach(function (s) {
				var row = make('tr');
				row.appendChild(make('td', s.name));
				row.appendChild(make('td', labelOf(s.kind)));
				row.appendChild(make('td', s.groupName));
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
		wizard = { step: 1, id: '', detail: null, name: '', group: '', groupName: '', groupValues: {}, values: {}, form: null, groupPick: null };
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
		}
		if (wizard.step === 3) { settingsStep(); }
		if (wizard.step === 4) { review(); }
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
		load.then(function () {
			if (wizard.step !== shown) { return; }
			var box = $('installSettings');
			box.textContent = '';
			wizard.form = settingsForm(wizard.detail.settings, wizard.values, {
				inherited: inheritedFor(wizard.detail.settings, wizard.groupValues), groupName: wizard.groupName });
			box.appendChild(wizard.form.element);
			var check = make('button', 'Check these settings');
			check.type = 'button';
			check.addEventListener('click', function () {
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
		var settings = wizard.detail.settings;
		var given = inheritedFor(settings, wizard.groupValues);
		var changed = settings.filter(function (s) {
			var v = wizard.values[s.key];
			return v !== undefined && v !== (given[s.key] !== undefined ? given[s.key] : s['default']);
		});
		dl.appendChild(make('dt', wizard.group ? 'Settings that are not the default or the group\u2019s' : 'Settings that are not the default'));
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
				if (r.status !== 200) { throw new Error('The server answered ' + r.status); }
				wizard.id = id;
				wizard.detail = r.data;
				wizard.name = r.data.label;
				wizard.values = {};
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
			wizard.step = 3;
			wizardShow();
		} else if (wizard.step === 3) {
			wizard.values = wizard.form.collect();
			wizard.step = 4;
			wizardShow();
		} else {
			$('next').disabled = true;
			api('POST', 'setups', { kind: wizard.id, name: wizard.name, group: wizard.group, settings: wizard.values }).then(function (r) {
				if (r.status === 201) {
					location.hash = '#/setup/' + encodeURIComponent(r.data.id);
					flash(wizard.name + ' is installed. It is not started yet.');
				} else if (r.status === 422) {
					wizard.step = 3;
					wizardShow();
					var rest = wizard.form.problems(r.data.problems);
					problem(rest.length ? describeProblems(rest) : 'Some settings can’t be used; they are marked.');
				} else {
					throw new Error((r.data && r.data.message) || ('The server answered ' + r.status));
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
			if (r.status !== 200) { throw new Error('The server answered ' + r.status); }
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
				current = { id: id, name: name, nameBad: nameBad, form: null, pick: null, state: s.state };
				return;
			}
			$('save').disabled = false;
			var pick = groupSelect(s.group ? s.group.id : '');
			box.appendChild(pick.element);
			var form = settingsForm(s.server.settings, s.values, {
				inherited: s.inherited, groupName: s.group ? s.group.name : '' });
			box.appendChild(form.element);
			current = { id: id, name: name, nameBad: nameBad, form: form, pick: pick, state: s.state };
		}).catch(function (e) { problem('That server could not be read: ' + e.message); });
	}

	// the state of the installed server on view, its ports, and the buttons that fit its state
	function showState(s) {
		var st = s.state;
		var line = labelOf(s.kind);
		var box = $('setupListeners');
		box.textContent = '';
		$('setupControls').hidden = !st;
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
			throw new Error((r.data && r.data.message) || ('The server answered ' + r.status));
		}).catch(function (e) { problem('It could not be done: ' + e.message); });
	}

	function save() {
		if (!current) { return; }
		flash('');
		problem('');
		current.nameBad.hidden = true;
		var form = current.form;
		$('save').disabled = true;
		api('PUT', 'setups/' + encodeURIComponent(current.id), { name: current.name.value, group: current.pick.value(), settings: form.collect() }).then(function (r) {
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
				});
				problem('Some settings can’t be used; they are marked.');
			} else {
				throw new Error((r.data && r.data.message) || ('The server answered ' + r.status));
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
			if (r.status !== 200) { throw new Error('The server answered ' + r.status); }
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
				throw new Error((r.data && r.data.message) || ('The server answered ' + r.status));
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
			if (r.status !== 204) { throw new Error((r.data && r.data.message) || ('The server answered ' + r.status)); }
			location.hash = '#/';
			flash(name + ' is deleted.');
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
			if (r.status !== 204) { throw new Error('The server answered ' + r.status); }
			location.hash = '#/';
			flash('The group ' + name + ' is deleted.');
		}).catch(function (e) { problem('It could not be deleted: ' + e.message); });
	}

	function addGroup() {
		var name = $('newGroup').value.trim();
		if (!name) { problem('A group needs a name.'); return; }
		api('POST', 'groups', { name: name }).then(function (r) {
			if (r.status !== 201) { throw new Error('The server answered ' + r.status); }
			$('newGroup').value = '';
			location.hash = '#/group/' + encodeURIComponent(r.data.id);
		}).catch(function (e) { problem('The group could not be made: ' + e.message); });
	}

	// ---------------------------------------------------------------- which user registry holds the users

	var registry = { types: [], form: null, exists: null };

	function registryProblem(text) {
		$('registryProblem').textContent = text || '';
		$('registryProblem').hidden = !text;
	}

	function registryPage() {
		show('registryPage');
		registryProblem('');
		$('registryAdminBox').hidden = true;
		$('registryNext').hidden = false;
		$('registryType').disabled = false;
		var changing = registryChosen;
		$('registryTitle').textContent = changing ? 'Change where the users are kept' : 'Where are the users kept?';
		$('registryNote').textContent = changing
			? 'Choose the kind of user registry and say where it is. Then sign in with an administrator, of its primary domain, that it knows (or make its first one). You are signed out, and sign in again with that administrator.'
			: 'The people who may sign in to this administration are kept in a user registry. Choose the kind, say where it is, and then sign in with an administrator that it knows (or make its first one).';
		api('GET', 'registries').then(function (r) {
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || ('The server answered ' + r.status)); }
			registry.types = r.data.types;
			var select = $('registryType');
			select.textContent = '';
			registry.types.forEach(function (t) { select.appendChild(new Option(t.label, t.id)); });
			return registryFields();
		}).catch(function (e) { registryProblem('The kinds of registry could not be read: ' + e.message); });
	}

	function registryFields() {
		var box = $('registryFields');
		box.textContent = '';
		registry.form = null;
		var type = $('registryType').value;
		if (!type) { return Promise.resolve(); }
		return api('GET', 'registries/' + encodeURIComponent(type)).then(function (r) {
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || ('The server answered ' + r.status)); }
			var initial = {};
			// a file of users is kept in the data store, with what else the process keeps
			if (/FileUserRegistry$/.test(type) && managerFolder) {
				initial['parley.iam.registry.file'] = managerFolder + (managerFolder.indexOf('\\') >= 0 ? '\\' : '/') + 'users.txt';
			}
			registry.form = settingsForm(r.data.settings, initial, {});
			box.appendChild(registry.form.element);
		});
	}

	function registryNext() {
		registryProblem('');
		if (!registry.form) { return; }
		var type = $('registryType').value;
		api('POST', 'registries/' + encodeURIComponent(type) + '/exists', { settings: registry.form.collect() }).then(function (r) {
			if (r.status !== 200) { registryProblem((r.data && r.data.message) || ('The server answered ' + r.status)); return; }
			registry.exists = !!r.data.exists;
			$('registryAdminBox').hidden = false;
			$('registryNext').hidden = true;
			$('registryType').disabled = true;
			$('registryPassword2Row').hidden = registry.exists;
			$('registryPassword').autocomplete = registry.exists ? 'current-password' : 'new-password';
			$('registryAdmin').value = registry.exists ? '' : signedInAs;
			$('registryPassword').value = '';
			$('registryPassword2').value = '';
			$('registryAdminNote').textContent = registry.exists
				? 'A user registry is already there. Sign in with an administrator of it, one of its primary domain.'
				: 'There is no user registry there yet. It will be made, with this as its first administrator. The name is name@domain, and its domain becomes the primary domain of the new registry.';
			$('registryUse').textContent = registry.exists ? 'Use this registry' : 'Make it and use it';
		}).catch(function (e) { registryProblem('The place could not be checked: ' + e.message); });
	}

	function registryBack() {
		$('registryAdminBox').hidden = true;
		$('registryNext').hidden = false;
		$('registryType').disabled = false;
		$('registryPassword').value = '';
		$('registryPassword2').value = '';
		registryProblem('');
	}

	function registryUse() {
		registryProblem('');
		var type = $('registryType').value;
		var base = 'registries/' + encodeURIComponent(type);
		var body = { settings: registry.form.collect(), admin: $('registryAdmin').value.trim(), password: $('registryPassword').value };
		if (!body.admin || !body.password) { registryProblem('The administrator needs a name and a password.'); return; }
		if (!registry.exists && body.password !== $('registryPassword2').value) { registryProblem('The two passwords are not the same.'); return; }
		var made = registry.exists ? Promise.resolve({ status: 201 }) : api('POST', base + '/create', body);
		made.then(function (r) {
			if (r.status !== 201) { registryProblem((r.data && r.data.message) || ('The server answered ' + r.status)); return null; }
			return api('POST', base + '/use', body).then(function (u) {
				$('registryPassword').value = '';
				$('registryPassword2').value = '';
				if (u.status !== 200) { registryProblem((u.data && u.data.message) || ('The server answered ' + u.status)); return null; }
				servers = [];
				fillServers();
				location.hash = '#/';
				return refreshManager().then(function () {
					route();
					$('managerNote').textContent = 'The users are now kept where you chose. Sign in with an administrator of that registry.';
				});
			});
		}).catch(function (e) { registryProblem('The registry could not be used: ' + e.message); });
	}

	// ---------------------------------------------------------------- where what is installed is kept

	function dataStorePage() {
		show('dataStorePage');
		$('dataStoreProblem').hidden = true;
		var changing = dataStoreChosen;
		$('dataStoreTitle').textContent = changing ? 'Change where what is installed is kept' : 'Where should what is installed be kept?';
		$('dataStoreChangeNote').hidden = !changing;
		$('dataStoreChangeNote').textContent = changing
			? 'It is kept in ' + currentDataStore + '. Everything installed is copied to the new place, which must be empty, and the old place is left as it is.'
			: '';
		$('saveDataStore').textContent = changing ? 'Copy to this place and use it' : 'Use this place';
		if (!$('dataStoreUrl').value && !changing) { $('dataStoreUrl').value = suggestedDataStore; }
	}

	function saveDataStore() {
		var box = $('dataStoreProblem');
		box.hidden = true;
		api('POST', 'manager/data-store', { url: $('dataStoreUrl').value, secret: $('dataStoreSecret').value }).then(function (r) {
			$('dataStoreSecret').value = '';
			if (r.status !== 200) {
				var list = (r.data && r.data.problems) || [];
				box.textContent = list.length ? list[0].message : (r.data && r.data.message) || ('The server answered ' + r.status);
				box.hidden = false;
				return null;
			}
			var changed = dataStoreChosen;
			dataStoreChosen = true;
			if (r.data && r.data.signedOut) {
				// the data store holds a user registry already: the person signs in with one of its users
				servers = [];
				fillServers();
				return refreshManager().then(function () {
					location.hash = '#/';
					route();
					$('managerNote').textContent = 'The data store holds a user registry. Sign in with one of its administrators.';
				});
			}
			return refreshManager().then(function (ok) { return ok && registryChosen ? loadServers() : null; }).then(function () {
				location.hash = '#/';
				route();
				if (changed) { flash('The installed servers are copied to ' + (r.data.dataStore || 'the new place') + ' (' + (r.data.copied || 0) + ' files). The old place is as it was.'); }
			});
		}).catch(function (e) { box.textContent = 'The data store could not be set: ' + e.message; box.hidden = false; });
	}

	// ---------------------------------------------------------------- users of the process

	function usersProblem(text) {
		$('usersProblem').textContent = text || '';
		$('usersProblem').hidden = !text;
	}

	function usersPage() {
		show('usersPage');
		usersProblem('');
		$('changePasswordBox').hidden = true;
		changing = null;
		var box = $('users');
		box.textContent = '';
		api('GET', 'users').then(function (r) {
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || ('The server answered ' + r.status)); }
			var table = make('table', null, 'list');
			var head = make('tr');
			['Name', 'Role', ''].forEach(function (h) { head.appendChild(make('th', h)); });
			table.appendChild(head);
			r.data.users.forEach(function (u) {
				var row = make('tr');
				row.appendChild(make('td', u.name));
				row.appendChild(make('td', !u.enabled ? 'Turned off' : u.administrator ? 'Administrator' : 'User'));
				var cell = make('td');
				var change = make('button', 'New password');
				change.type = 'button';
				change.addEventListener('click', function () { changeUserPassword(u.name); });
				var remove = make('button', 'Remove', 'danger');
				remove.type = 'button';
				remove.addEventListener('click', function () { removeUser(u.name); });
				cell.appendChild(change);
				cell.appendChild(remove);
				row.appendChild(cell);
				table.appendChild(row);
			});
			box.appendChild(table);
		}).catch(function (e) { usersProblem('The users could not be read: ' + e.message); });
	}

	function addUser() {
		usersProblem('');
		api('POST', 'users', { name: $('newUser').value, password: $('newUserPassword').value,
			administrator: $('newUserAdministrator').checked }).then(function (r) {
			$('newUserPassword').value = '';
			if (r.status !== 201) { throw new Error((r.data && r.data.message) || ('The server answered ' + r.status)); }
			$('newUser').value = '';
			usersPage();
		}).catch(function (e) { usersProblem('The user could not be added: ' + e.message); });
	}

	var changing = null; // the user whose password is being changed

	function changeUserPassword(name) {
		changing = name;
		$('changePasswordTitle').textContent = 'A new password for ' + name;
		$('changePassword').value = '';
		$('changePasswordBox').hidden = false;
		$('changePassword').focus();
	}

	function saveChangePassword() {
		var name = changing;
		var password = $('changePassword').value;
		if (!name || !password) { usersProblem('A new password is needed.'); return; }
		usersProblem('');
		api('PUT', 'users/' + encodeURIComponent(name), { password: password }).then(function (r) {
			$('changePassword').value = '';
			if (r.status !== 200) { throw new Error((r.data && r.data.message) || ('The server answered ' + r.status)); }
			$('changePasswordBox').hidden = true;
			changing = null;
			flash('The password of ' + name + ' was changed.');
		}).catch(function (e) { usersProblem('The password could not be changed: ' + e.message); });
	}

	function removeUser(name) {
		if (!window.confirm('Remove the user ' + name + '?')) { return; }
		api('DELETE', 'users/' + encodeURIComponent(name)).then(function (r) {
			if (r.status !== 204) { throw new Error((r.data && r.data.message) || ('The server answered ' + r.status)); }
			usersPage();
		}).catch(function (e) { usersProblem('The user could not be removed: ' + e.message); });
	}

	// ---------------------------------------------------------------- pages

	function route() {
		var flashed = !$('flash').hidden;
		problem('');
		var parts = location.hash.replace(/^#\/?/, '').split('/');
		if (signedIn && !dataStoreChosen) { flash(''); dataStorePage(); }
		else if (signedIn && !registryChosen) { flash(''); registryPage(); }
		else if (parts[0] === 'registry' && primaryAdmin) { flash(''); registryPage(); }
		else if (parts[0] === 'data-store' && primaryAdmin) { flash(''); dataStorePage(); }
		else if (parts[0] === 'users' && usersChangeable) { flash(''); usersPage(); }
		else if (parts[0] === 'install') { flash(''); install(); }
		else if (parts[0] === 'group' && parts[1]) { flash(''); group(decodeURIComponent(parts[1])); }
		else if (parts[0] === 'setup' && parts[1]) { if (!flashed) { flash(''); } setup(decodeURIComponent(parts[1])); }
		else { flash(''); home(); }
	}

	$('server').addEventListener('change', function () {
		var chosen = servers.filter(function (s) { return s.id === $('server').value; })[0];
		$('description').textContent = chosen ? chosen.description : '';
		$('next').disabled = !chosen;
	});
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
	$('saveDataStore').addEventListener('click', saveDataStore);
	$('registryType').addEventListener('change', function () { registryFields().catch(function (e) { registryProblem(e.message); }); });
	$('registryNext').addEventListener('click', registryNext);
	$('registryBack').addEventListener('click', registryBack);
	$('registryUse').addEventListener('click', registryUse);
	$('addUser').addEventListener('click', addUser);
	$('saveChangePassword').addEventListener('click', saveChangePassword);
	$('cancelChangePassword').addEventListener('click', function () { $('changePasswordBox').hidden = true; changing = null; });
	$('password').addEventListener('keydown', function (e) { if (e.key === 'Enter' && !firstAdministrator) { signIn(); } });
	$('password2').addEventListener('keydown', function (e) { if (e.key === 'Enter') { signIn(); } });
	$('saveGroup').addEventListener('click', saveGroup);
	$('deleteSetup').addEventListener('click', deleteSetup);
	$('deleteGroup').addEventListener('click', deleteGroup);
	$('addGroup').addEventListener('click', addGroup);
	$('newGroup').addEventListener('keydown', function (e) { if (e.key === 'Enter') { addGroup(); } });
	$('name').addEventListener('keydown', function (e) { if (e.key === 'Enter') { next(); } });
	window.addEventListener('hashchange', route);

	function fillServers() {
		var select = $('server');
		select.textContent = '';
		select.appendChild(new Option(servers.length ? 'Select a server…' : 'No servers are available', ''));
		servers.forEach(function (s) { select.appendChild(new Option(s.label, s.id)); });
		select.disabled = servers.length === 0;
	}

	// the look and feel dialog button, in the title bar
	ParleyLook.init({ settings: [] }).then(function () {
		$('look').appendChild(ParleyLook.button());
	});

	refreshManager().then(function (ok) { return ok && registryChosen && dataStoreChosen ? loadServers() : null; }).then(route).catch(function (e) {
		$('server').textContent = '';
		$('server').appendChild(new Option('Unavailable', ''));
		problem('The list of servers could not be read: ' + e.message);
		route();
	});
})();
