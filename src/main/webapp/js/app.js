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
		['home', 'wizard', 'setup', 'groupPage'].forEach(function (s) { $(s).hidden = s !== name; });
	}
	function labelOf(kind) {
		var found = servers.filter(function (s) { return s.id === kind; })[0];
		return found ? found.label : kind;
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
			['Name', 'Server', 'Group', ''].forEach(function (h) { head.appendChild(make('th', h)); });
			table.appendChild(head);
			r.data.setups.forEach(function (s) {
				var row = make('tr');
				row.appendChild(make('td', s.name));
				row.appendChild(make('td', labelOf(s.kind)));
				row.appendChild(make('td', s.groupName));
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
		$('ports').hidden = true;
		loadGroups().then(function () { return api('GET', 'setups/' + encodeURIComponent(id)); }).then(function (r) {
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
			showPorts(id, s.ports || []);
			var pick = groupSelect(s.group ? s.group.id : '');
			box.appendChild(pick.element);
			var form = settingsForm(s.server.settings, s.values, {
				inherited: s.inherited, groupName: s.group ? s.group.name : '' });
			box.appendChild(form.element);
			current = { id: id, name: name, nameBad: nameBad, form: form, pick: pick };
		}).catch(function (e) { problem('That server could not be read: ' + e.message); });
	}

	// ---------------------------------------------------------------- the ports of one installed server

	var PORT_FIELDS = [
		{ key: 'name', label: 'Name', help: 'Letters, digits, - and _. “main” is the server’s own port.' },
		{ key: 'port', label: 'Port', help: '0 to 65535; 0 is any free port.' },
		{ key: 'address', label: 'Address', help: 'The address to listen on. Empty is all of them.' },
		{ key: 'secure', label: 'Connections are TLS from the first byte', choices: [['', 'No'], ['true', 'Yes']] },
		{ key: 'maxConnections', label: 'Most connections at once', help: 'Empty is no limit.' },
		{ key: 'required', label: 'If it can’t be opened', choices: [['', 'The server doesn’t start'], ['false', 'The server runs without it']] },
		{ key: 'retryInterval', label: 'Try again after', help: 'Only for a port the server can run without, e.g. 30s or 5m. Empty is the server’s own.' }
	];
	var portState = null;   // { id, list }

	function showPorts(id, list) {
		portState = { id: id, list: list };
		$('ports').hidden = false;
		$('portProblem').hidden = true;
		$('portEdit').hidden = true;
		$('portEdit').textContent = '';
		$('addPort').disabled = false;
		renderPorts();
	}

	function renderPorts() {
		var box = $('portList');
		box.textContent = '';
		var list = portState.list;
		if (!list.length) {
			box.appendChild(make('p', 'No ports added.', 'note'));
			return;
		}
		var table = make('table', null, 'list');
		var head = make('tr');
		['Name', 'Port', 'Address', 'TLS', 'Limit', 'Required', 'Try again', ''].forEach(function (h) { head.appendChild(make('th', h)); });
		table.appendChild(head);
		list.forEach(function (p, i) {
			var row = make('tr');
			[p.name, p.port, p.address || 'all', p.secure === 'true' ? 'yes' : 'no', p.maxConnections || 'none',
				p.required === 'false' ? 'no' : 'yes', p.retryInterval || 'default'].forEach(function (v) { row.appendChild(make('td', v)); });
			var actions = make('td');
			var edit = make('button', 'Edit');
			edit.type = 'button';
			edit.addEventListener('click', function () { editPort(i); });
			var remove = make('button', 'Remove');
			remove.type = 'button';
			remove.setAttribute('aria-label', 'Remove port ' + p.name);
			remove.addEventListener('click', function () {
				if (window.confirm('Remove the port ' + p.name + '?')) {
					savePorts(list.filter(function (x, j) { return j !== i; }), 'Removed port ' + p.name + '.');
				}
			});
			actions.appendChild(edit);
			actions.appendChild(document.createTextNode(' '));
			actions.appendChild(remove);
			row.appendChild(actions);
			table.appendChild(row);
		});
		box.appendChild(table);
	}

	/** the form that adds a port (index -1) or changes the one at an index */
	function editPort(index) {
		var edit = $('portEdit');
		edit.textContent = '';
		edit.hidden = false;
		$('addPort').disabled = true;
		$('portProblem').hidden = true;
		var existing = index >= 0 ? portState.list[index] : {};
		edit.appendChild(make('h3', index >= 0 ? 'Change port ' + existing.name : 'Add a port'));
		var inputs = {};
		PORT_FIELDS.forEach(function (f) {
			var wrap = make('div', null, 'setting');
			var label = make('label', f.label);
			var input;
			if (f.choices) {
				input = make('select');
				f.choices.forEach(function (c) { input.appendChild(new Option(c[1], c[0])); });
			} else {
				input = make('input');
				input.type = 'text';
				input.autocomplete = 'off';
			}
			input.id = 'port_' + f.key;
			label.setAttribute('for', input.id);
			input.value = existing[f.key] || '';
			inputs[f.key] = input;
			wrap.appendChild(label);
			wrap.appendChild(input);
			if (f.help) { wrap.appendChild(make('p', f.help, 'help')); }
			edit.appendChild(wrap);
		});
		var actions = make('p', null, 'actions');
		var ok = make('button', index >= 0 ? 'Save port' : 'Add port');
		ok.type = 'button';
		var cancel = make('button', 'Cancel');
		cancel.type = 'button';
		actions.appendChild(ok);
		actions.appendChild(cancel);
		edit.appendChild(actions);
		function close() { edit.hidden = true; edit.textContent = ''; $('addPort').disabled = false; }
		cancel.addEventListener('click', close);
		ok.addEventListener('click', function () {
			var port = {};
			PORT_FIELDS.forEach(function (f) {
				var v = inputs[f.key].value.trim();
				if (v) { port[f.key] = v; }
			});
			var list = portState.list.slice();
			if (index >= 0) { list[index] = port; } else { list.push(port); }
			savePorts(list, index >= 0 ? 'Saved port ' + (port.name || '') + '.' : 'Added port ' + (port.name || '') + '.', close);
		});
		inputs.name.focus();
	}

	function savePorts(list, message, done) {
		var id = portState.id;
		$('portProblem').hidden = true;
		api('PUT', 'setups/' + encodeURIComponent(id) + '/ports', { ports: list }).then(function (r) {
			if (r.status === 200) {
				portState.list = r.data.ports;
				renderPorts();
				if (done) { done(); }
				flash(message);
			} else if (r.status === 422) {
				$('portProblem').textContent = describeProblems(r.data.problems);
				$('portProblem').hidden = false;
			} else {
				throw new Error('The server answered ' + r.status);
			}
		}).catch(function (e) { problem('The ports could not be saved: ' + e.message); });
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
				throw new Error('The server answered ' + r.status);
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
				throw new Error('The server answered ' + r.status);
			}
		}).catch(function (e) { problem('It could not be saved: ' + e.message); $('saveGroup').disabled = false; });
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

	// ---------------------------------------------------------------- pages

	function route() {
		var flashed = !$('flash').hidden;
		problem('');
		var parts = location.hash.replace(/^#\/?/, '').split('/');
		if (parts[0] === 'install') { flash(''); install(); }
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
	$('addPort').addEventListener('click', function () { if (portState) { editPort(-1); } });
	$('saveGroup').addEventListener('click', saveGroup);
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
