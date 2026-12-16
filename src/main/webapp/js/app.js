// The one page: a drop down of the servers that can be installed. The list comes from the server (GET api/servers).
(function () {
	'use strict';

	var select = document.getElementById('server');
	var description = document.getElementById('description');
	var problem = document.getElementById('problem');
	var servers = [];

	function fail(text) {
		problem.textContent = text;
		problem.hidden = false;
	}

	function fill() {
		select.innerHTML = '';
		var none = document.createElement('option');
		none.value = '';
		none.textContent = servers.length ? 'Select a server…' : 'No servers are available';
		select.appendChild(none);
		servers.forEach(function (s) {
			var o = document.createElement('option');
			o.value = s.id;
			o.textContent = s.label;
			select.appendChild(o);
		});
		select.disabled = servers.length === 0;
	}

	select.addEventListener('change', function () {
		var chosen = servers.filter(function (s) { return s.id === select.value; })[0];
		description.textContent = chosen ? chosen.description : '';
	});

	// the look and feel dialog button, in the title bar
	ParleyLook.init({ settings: [] }).then(function () {
		document.getElementById('look').appendChild(ParleyLook.button());
	});

	fetch('api/servers', { headers: { 'Accept': 'application/json' } })
		.then(function (r) {
			if (!r.ok) { throw new Error('The server answered ' + r.status); }
			return r.json();
		})
		.then(function (list) { servers = list.servers; fill(); })
		.catch(function (e) {
			select.innerHTML = '<option>Unavailable</option>';
			fail('The list of servers could not be read: ' + e.message);
		});
})();
