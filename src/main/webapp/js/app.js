// The pages: what is installed, installing a server in four steps, and the settings of one installed server, to see
// and to change. Nothing here knows about any one kind of server: the settings come from the server (GET api/servers/<id>).
(function () {
	'use strict';

	var STEPS = ['Server', 'Name', 'Settings', 'Review'];
	var $ = function (id) { return document.getElementById(id); };
	var servers = [];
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
		['home', 'wizard', 'setup'].forEach(function (s) { $(s).hidden = s !== name; });
	}
	function labelOf(kind) {
		var found = servers.filter(function (s) { return s.id === kind; })[0];
		return found ? found.label : kind;
	}

	// ---------------------------------------------------------------- a form of a server's settings

	// Shows the settings the server describes. values holds what has been set, by full name; a setting that is not in it
	// shows the server's default. Returns { element, collect(), problems(list) }.
	function settingsForm(settings, values, openAdvanced) {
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
			var shown = values[s.key] !== undefined ? values[s.key] : s['default'];
			var input;
			if (s.type === 'true_false') {
				input = make('select');
				['true', 'false'].forEach(function (w) { input.appendChild(new Option(w, w)); });
				input.value = String(shown).toLowerCase() === 'true' ? 'true' : 'false';
			} else if (s.type === 'choice' && s.allowed) {
				input = make('select');
				if (!s.required && !s['default']) { input.appendChild(new Option('', '')); }
				s.allowed.forEach(function (w) { input.appendChild(new Option(w, w)); });
				input.value = shown;
			} else {
				input = make('input');
				input.type = 'text';
				input.autocomplete = 'off';
				input.value = shown;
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
			var changed = advanced.some(function (s) { return values[s.key] !== undefined && values[s.key] !== s['default']; });
			box.checked = !!openAdvanced || changed;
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

	function describeProblems(list) {
		return list.map(function (p) { return p.key + ' ' + p.message; }).join('; ');
	}

	// ---------------------------------------------------------------- what is installed

	function home() {
		show('home');
		var box = $('installed');
		box.textContent = '';
		api('GET', 'setups').then(function (r) {
			if (r.status !== 200) { throw new Error('The server answered ' + r.status); }
			$('location').textContent = r.data.location ? 'What is installed is kept in ' + r.data.location : '';
			if (!r.data.setups.length) {
				box.appendChild(make('p', 'Nothing is installed yet.', 'note'));
				return;
			}
			var table = make('table', null, 'list');
			var head = make('tr');
			['Name', 'Server', ''].forEach(function (h) { head.appendChild(make('th', h)); });
			table.appendChild(head);
			r.data.setups.forEach(function (s) {
				var row = make('tr');
				row.appendChild(make('td', s.name));
				row.appendChild(make('td', labelOf(s.kind)));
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
		wizard = { step: 1, id: '', detail: null, name: '', values: {}, form: null };
		show('wizard');
		wizardShow();
	}

	function wizardShow() {
		problem('');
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
		if (wizard.step === 2) { $('name').value = wizard.name; $('name').focus(); }
		if (wizard.step === 3) {
			var box = $('installSettings');
			box.textContent = '';
			wizard.form = settingsForm(wizard.detail.settings, wizard.values);
			box.appendChild(wizard.form.element);
			var check = make('button', 'Check these settings');
			check.type = 'button';
			check.addEventListener('click', function () {
				wizard.values = wizard.form.collect();
				check.disabled = true;
				api('POST', 'servers/' + encodeURIComponent(wizard.id) + '/check', { settings: wizard.values }).then(function (r) {
					check.disabled = false;
					var rest = wizard.form.problems(r.data && r.data.problems);
					if (rest.length) { problem(describeProblems(rest)); }
					else if (!r.data.problems.length) { flash('These settings can be used.'); setTimeout(function () { flash(''); }, 3000); }
				});
			});
			box.appendChild(make('p', null, 'actions')).appendChild(check);
		}
		if (wizard.step === 4) { review(); }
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
		var settings = wizard.detail.settings;
		var changed = settings.filter(function (s) {
			var v = wizard.values[s.key];
			return v !== undefined && v !== s['default'];
		});
		dl.appendChild(make('dt', 'Settings that are not the default'));
		if (!changed.length) { dl.appendChild(make('dd', 'None: it uses the server’s defaults.')); }
		changed.forEach(function (s) { dl.appendChild(make('dd', s.label + ' (' + s.key + '): ' + wizard.values[s.key])); });
		box.appendChild(dl);
		box.appendChild(make('p', 'Installing keeps these settings. The server is not started: you can look at them and change them afterwards.', 'note'));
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
			wizard.step = 3;
			wizardShow();
		} else if (wizard.step === 3) {
			wizard.values = wizard.form.collect();
			wizard.step = 4;
			wizardShow();
		} else {
			$('next').disabled = true;
			api('POST', 'setups', { kind: wizard.id, name: wizard.name, settings: wizard.values }).then(function (r) {
				if (r.status === 201) {
					location.hash = '#/setup/' + encodeURIComponent(r.data.id);
					flash(wizard.name + ' is installed. It is not started yet.');
				} else if (r.status === 422) {
					wizard.step = 3;
					wizardShow();
					var rest = wizard.form.problems(r.data.problems);
					problem(rest.length ? describeProblems(rest) : 'Some settings can’t be used; they are marked.');
				} else {
					throw new Error('The server answered ' + r.status);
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
		api('GET', 'setups/' + encodeURIComponent(id)).then(function (r) {
			if (r.status !== 200) { throw new Error('The server answered ' + r.status); }
			var s = r.data;
			$('setupTitle').textContent = s.name;
			$('setupState').textContent = labelOf(s.kind) + ' — installed, not started. Starting and stopping come with the service that runs the servers.';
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
				box.appendChild(make('p', 'This kind of server (' + s.kind + ') is not on this application’s class path, so its settings can’t be shown.', 'problem'));
				$('save').disabled = true;
				return;
			}
			$('save').disabled = false;
			var form = settingsForm(s.server.settings, s.values);
			box.appendChild(form.element);
			current = { id: id, name: name, nameBad: nameBad, form: form };
		}).catch(function (e) { problem('That server could not be read: ' + e.message); });
	}

	function save() {
		if (!current) { return; }
		flash('');
		problem('');
		current.nameBad.hidden = true;
		var form = current.form;
		$('save').disabled = true;
		api('PUT', 'setups/' + encodeURIComponent(current.id), { name: current.name.value, settings: form.collect() }).then(function (r) {
			$('save').disabled = false;
			if (r.status === 200) {
				form.problems([]);
				$('setupTitle').textContent = current.name.value.trim();
				flash('Saved.');
			} else if (r.status === 422) {
				var rest = form.problems(r.data.problems);
				rest.forEach(function (p) {
					if (p.key === 'name') { current.nameBad.textContent = p.message; current.nameBad.hidden = false; }
				});
				problem('Some settings can’t be used; they are marked.');
			} else {
				throw new Error('The server answered ' + r.status);
			}
		}).catch(function (e) { problem('It could not be saved: ' + e.message); $('save').disabled = false; });
	}

	// ---------------------------------------------------------------- pages

	function route() {
		var flashed = !$('flash').hidden;
		problem('');
		var parts = location.hash.replace(/^#\/?/, '').split('/');
		if (parts[0] === 'install') { flash(''); install(); }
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

	api('GET', 'servers').then(function (r) {
		if (r.status !== 200) { throw new Error('The server answered ' + r.status); }
		servers = r.data.servers;
		fillServers();
		route();
	}).catch(function (e) {
		$('server').textContent = '';
		$('server').appendChild(new Option('Unavailable', ''));
		problem('The list of servers could not be read: ' + e.message);
	});
})();
