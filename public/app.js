const messageEl = document.getElementById('message');
const REFRESH_INTERVAL_MS = 5000;
const pendingForms = new Set();

let isRefreshingMachines = false;
let isRefreshingNotifications = false;
let refreshTimerId = null;

function showMessage(text, isSuccess) {
  messageEl.textContent = text;
  messageEl.style.color = isSuccess ? '#527b65' : '#b65b47';
}

function createNotificationsArea() {
  const section = document.createElement('section');
  section.id = 'notifications-area';
  section.className = 'panel';
  section.style.marginTop = '20px';
  section.setAttribute('aria-live', 'polite');

  const heading = document.createElement('h3');
  heading.textContent = 'Notifications';

  const list = document.createElement('ul');
  list.id = 'notifications';
  list.style.marginBottom = '0';

  const pushButton = document.createElement('button');
pushButton.id = 'enable-push';
pushButton.type = 'button';
pushButton.textContent = 'Enable Browser Notifications';
pushButton.style.marginBottom = '12px';

pushButton.addEventListener('click', enablePushNotifications);

section.append(heading, pushButton, list);
  messageEl.insertAdjacentElement('beforebegin', section);
  return list;
}

const notificationsList = createNotificationsArea();

function showNotificationsMessage(text, isError) {
  notificationsList.replaceChildren();

  const item = document.createElement('li');
  item.textContent = text;
  if (isError) {
    item.style.color = '#b65b47';
  }
  notificationsList.append(item);
}

function validateForm(formId, form) {
  if (formId === 'register') {
    const name = form.elements.namedItem('name').value.trim();
    if (!name) {
      return 'Please enter your name before registering a machine.';
    }
    if (name.length > 40) {
      return 'Your name must be 40 characters or fewer.';
    }
  }
  if (formId === 'ping') {
  const name = form.elements.namedItem('name').value.trim();

  if (!name) {
    return 'Please enter your name before sending a ping.';
  }

  if (name.length > 40) {
    return 'Your name must be 40 characters or fewer.';
  }
}
  const type = form.elements.namedItem('type').value;
  const number = Number(form.elements.namedItem('number').value);
  if (type !== 'Washer' && type !== 'Dryer') {
    return 'Please choose Washer or Dryer.';
  }
  if (!Number.isInteger(number) || number < 1 || number > 4) {
    return 'Please choose a valid machine number (1 to 4).';
  }

  return null;
}

function createMachineCard(machine) {
  const card = document.createElement('div');
  card.className = 'machine';

  const title = document.createElement('strong');
  title.textContent = `${machine.type} ${machine.number}`;

  const status = document.createElement('span');
  status.className = `status ${machine.occupied ? 'occupied' : 'available'}`;
  status.textContent = machine.occupied ? 'Occupied' : 'Available';

  const owner = document.createElement('div');
  owner.className = 'owner';
  owner.textContent = machine.occupied ? `In use by ${machine.name}` : 'Ready to use';

  card.append(title, status, owner);
  return card;
}

async function requestJson(path, options) {
  const response = await fetch(path, {
    ...options,
    credentials: 'same-origin'
  });

  let result;
  try {
    result = await response.json();
  } catch (error) {
    throw new Error('The server returned an invalid response.');
  }

  if (!response.ok) {
    throw new Error(result && result.message
      ? result.message
      : `Request failed with status ${response.status}.`);
  }

  return result;
}

async function refreshMachines() {
  if (isRefreshingMachines) {
    return;
  }
  isRefreshingMachines = true;

  try {
    const machines = await requestJson('/api/machines', { method: 'GET' });
    if (!Array.isArray(machines)) {
      throw new Error('The server returned an invalid machine list.');
    }

    let usedCount = 0;
    for (const type of ['Washer', 'Dryer']) {
      const target = document.getElementById(type === 'Washer' ? 'washers' : 'dryers');
      if (!target) {
        continue;
      }

      target.replaceChildren();
      for (const machine of machines.filter((item) => item.type === type)) {
        if (machine.occupied) {
          usedCount += 1;
        }
        target.append(createMachineCard(machine));
      }
    }

    document.getElementById('total').textContent = String(machines.length);
    document.getElementById('occupied').textContent = String(usedCount);
    document.getElementById('available').textContent = String(machines.length - usedCount);
  } catch (error) {
    showMessage(`Could not load machines: ${error.message}`, false);
  } finally {
    isRefreshingMachines = false;
  }
}

async function refreshNotifications() {
  if (isRefreshingNotifications) {
    return;
  }
  isRefreshingNotifications = true;

  try {
    const notifications = await requestJson('/api/notifications', { method: 'GET' });
    if (!Array.isArray(notifications)) {
      throw new Error('The server returned an invalid notification list.');
    }

    notificationsList.replaceChildren();
    if (notifications.length === 0) {
      showNotificationsMessage('No notifications yet.', false);
      return;
    }

    for (const notification of notifications) {
      const item = document.createElement('li');
      item.textContent = notification.message || notification.title || 'New notification';
      notificationsList.append(item);
    }
  } catch (error) {
    if (error.message === 'Register your laundry first.') {
      showNotificationsMessage('Register your laundry to receive notifications.', false);
    } else {
      showNotificationsMessage(`Could not load notifications: ${error.message}`, true);
    }
  } finally {
    isRefreshingNotifications = false;
  }
}

async function refresh() {
  await Promise.all([refreshMachines(), refreshNotifications()]);
}

function createFormPayload(formId, form) {
  const payload = new URLSearchParams();

  if (formId === 'register' || formId === 'ping') {
    payload.append('name', form.elements.namedItem('name').value.trim());
  }

  payload.append('type', form.elements.namedItem('type').value);
  payload.append('number', form.elements.namedItem('number').value);

  return payload;
}

async function handleFormSubmit(formId, form, path) {
  if (pendingForms.has(form)) {
    return;
  }

  const validationError = validateForm(formId, form);
  if (validationError) {
    showMessage(validationError, false);
    return;
  }

  pendingForms.add(form);
  const submitButton = form.querySelector('button[type="submit"], button');
  const originalButtonText = submitButton ? submitButton.textContent : '';
  if (submitButton) {
    submitButton.disabled = true;
    submitButton.textContent = 'Please wait...';
  }

  try {
    const result = await requestJson(path, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: createFormPayload(formId, form)
    });

    showMessage(result.message || 'Action completed.', true);
    form.reset();
    await refresh();
  } catch (error) {
    showMessage(error.message || 'Request failed. Please try again.', false);
  } finally {
    pendingForms.delete(form);
    if (submitButton) {
      submitButton.disabled = false;
      submitButton.textContent = originalButtonText;
    }
  }
}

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

function startPolling() {
  if (refreshTimerId !== null) {
    clearInterval(refreshTimerId);
  }

  refresh();
  refreshTimerId = setInterval(refresh, REFRESH_INTERVAL_MS);
}


function urlBase64ToUint8Array(base64String) {
  const padding = '='.repeat((4 - base64String.length % 4) % 4);
  const base64 = (base64String + padding)
    .replace(/-/g, '+')
    .replace(/_/g, '/');

  const rawData = atob(base64);
  const output = new Uint8Array(rawData.length);

  for (let i = 0; i < rawData.length; i++) {
    output[i] = rawData.charCodeAt(i);
  }

  return output;
}

async function enablePushNotifications() {
  try {
    if (!('serviceWorker' in navigator) ||
        !('PushManager' in window)) {
      throw new Error('Your browser does not support push notifications.');
    }

    if (!window.isSecureContext) {
      throw new Error('Push notifications require HTTPS or localhost.');
    }

    const permission = await Notification.requestPermission();

    if (permission !== 'granted') {
      throw new Error('Notification permission was not granted.');
    }

    const registration =
      await navigator.serviceWorker.register('/sw.js');

    const keyResult = await requestJson(
      '/api/push/public-key',
      { method: 'GET' }
    );

    let subscription =
      await registration.pushManager.getSubscription();

    if (!subscription) {
      subscription = await registration.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey:
          urlBase64ToUint8Array(keyResult.publicKey)
      });
    }

    await requestJson('/api/register-token', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json'
      },
      body: JSON.stringify(subscription)
    });

    showMessage('Browser notifications enabled successfully!', true);

  } catch (error) {
    showMessage(
      `Could not enable browser notifications: ${error.message}`,
      false
    );
  }
}

// =====================================
// LAUNDERYPING AI FAQ ASSISTANT
// =====================================

function initAIAssistant() {
  const questionButtons = document.querySelectorAll('.ai-question');
  const answerArea = document.getElementById('ai-answer');

  if (!answerArea || questionButtons.length === 0) {
    return;
  }

  questionButtons.forEach((button) => {
    button.addEventListener('click', async () => {
      const question = button.dataset.aiQuestion;

      if (!question) {
        return;
      }

      questionButtons.forEach((item) => {
        item.disabled = true;
      });

      answerArea.replaceChildren();

      const loading = document.createElement('p');
      loading.className = 'ai-loading';
      loading.textContent = 'LaundryPing AI is thinking...';
      answerArea.append(loading);

      try {
        const result = await requestJson('/api/ai/ask', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json'
          },
          body: JSON.stringify({ question })
        });

        answerArea.replaceChildren();

        const heading = document.createElement('h4');
        heading.textContent = 'LaundryPing AI says:';

        const answer = document.createElement('p');
        answer.textContent = result.answer || 'No answer was returned.';

        answerArea.append(heading, answer);

      } catch (error) {
        answerArea.replaceChildren();

        const errorText = document.createElement('p');
        errorText.textContent =
          `Sorry, the AI assistant is unavailable: ${error.message}`;

        answerArea.append(errorText);

      } finally {
        questionButtons.forEach((item) => {
          item.disabled = false;
        });
      }
    });
  });
}

initAIAssistant();
initForms();
startPolling();
