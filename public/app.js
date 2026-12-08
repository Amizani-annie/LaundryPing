const messageEl = document.getElementById('message');
const REFRESH_INTERVAL_MS = 5000;

let isRefreshing = false;
let refreshTimerId = null;

/**
 * Displays a status or error message in the shared #message area.
 */
function showMessage(text, isSuccess) {
  messageEl.textContent = text;
  messageEl.style.color = isSuccess ? '#527b65' : '#b65b47';
}

/**
 * Validates form inputs before sending a request to the backend.
 * Returns an error string if invalid, or null if valid.
 */
function validateForm(formId, form) {
  if (formId === 'register') {
    const nameInput = form.elements.namedItem('name');
    const typeInput = form.elements.namedItem('type');
    const numberInput = form.elements.namedItem('number');

    const name = nameInput ? nameInput.value.trim() : '';
    const type = typeInput ? typeInput.value.trim() : '';
    const num = numberInput ? Number(numberInput.value) : 0;

    if (!name) {
      return 'Please enter your name before registering a machine.';
    }
    if (type !== 'Washer' && type !== 'Dryer') {
      return 'Please choose Washer or Dryer.';
    }
    if (!Number.isInteger(num) || num < 1 || num > 4) {
      return 'Please choose a valid machine number (1 to 4).';
    }
  }

  return null;
}

/**
 * Renders a single machine card using existing CSS classes.
 */
function createMachineCard(machine, type) {
  const card = document.createElement('div');
  card.className = 'machine';

  const title = document.createElement('strong');
  title.textContent = `${type} ${machine.number}`;

  const status = document.createElement('span');
  status.className = `status ${machine.occupied ? 'occupied' : 'available'}`;
  status.textContent = machine.occupied ? 'Occupied' : 'Available';

  const owner = document.createElement('div');
  owner.className = 'owner';
  owner.textContent = machine.occupied ? `In use by ${machine.name}` : 'Ready to use';

  card.append(title, status, owner);
  return card;
}

/**
 * Fetches the latest machine list and updates the boards and summary counts.
 * Skips overlapping calls if a refresh is already in progress.
 */
async function refresh() {
  if (isRefreshing) {
    return;
  }

  isRefreshing = true;

  try {
    const response = await fetch('/api/machines');
    if (!response.ok) {
      throw new Error(`Server returned status ${response.status}`);
    }

    const data = await response.json();
    let usedCount = 0;

    for (const type of ['Washer', 'Dryer']) {
      const target = document.getElementById(type === 'Washer' ? 'washers' : 'dryers');
      if (!target) {
        continue;
      }

      target.innerHTML = '';
      const matchingMachines = data.filter((item) => item.type === type);

      for (const machine of matchingMachines) {
        if (machine.occupied) {
          usedCount += 1;
        }
        target.append(createMachineCard(machine, type));
      }
    }

    document.getElementById('total').textContent = String(data.length);
    document.getElementById('occupied').textContent = String(usedCount);
    document.getElementById('available').textContent = String(data.length - usedCount);
  } catch (error) {
    showMessage('Cannot connect. Check that the Java server is running.', false);
  } finally {
    isRefreshing = false;
  }
}

/**
 * Submits a form to the given backend route, shows feedback, and refreshes state.
 */
async function handleFormSubmit(formId, form, path) {
  const validationError = validateForm(formId, form);
  if (validationError) {
    showMessage(validationError, false);
    return;
  }

  const submitButton = form.querySelector('button[type="submit"], button');
  const originalButtonText = submitButton ? submitButton.textContent : '';

  if (submitButton) {
    submitButton.disabled = true;
    submitButton.textContent = 'Please wait...';
  }

  try {
    const payload = new URLSearchParams();
    for (const [key, value] of new FormData(form).entries()) {
      payload.append(key, typeof value === 'string' ? value.trim() : String(value));
    }

    const response = await fetch(path, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: payload
    });

    let result = null;
    try {
      result = await response.json();
    } catch (parseError) {
      result = null;
    }

    const fallbackMessage = response.ok
      ? 'Action completed.'
      : 'Request failed. Please try again.';
    const text = result && result.message ? result.message : fallbackMessage;

    showMessage(text, response.ok);

    if (response.ok) {
      form.reset();
    }

    // Refresh machine availability after any action
    await refresh();
  } catch (error) {
    showMessage('Cannot connect. Check that the Java server is running.', false);
  } finally {
    if (submitButton) {
      submitButton.disabled = false;
      submitButton.textContent = originalButtonText;
    }
  }
}

/**
 * Attaches submit listeners to registration, ping, and collection forms.
 */
function initForms() {
  const formRoutes = [
    ['register', '/api/register'],
    ['ping', '/api/ping'],
    ['collect', '/api/collect']
  ];

  for (const [id, path] of formRoutes) {
    const form = document.getElementById(id);
    if (!form) {
      continue;
    }

    form.addEventListener('submit', (event) => {
      event.preventDefault();
      handleFormSubmit(id, form, path);
    });
  }
}

/**
 * Starts initial load and non-overlapping periodic polling.
 */
function startPolling() {
  if (refreshTimerId !== null) {
    clearInterval(refreshTimerId);
  }

  refresh();
  refreshTimerId = setInterval(() => {
    refresh();
  }, REFRESH_INTERVAL_MS);
}

initForms();
startPolling();