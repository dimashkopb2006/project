const messageList = document.querySelector('[data-message-feed]');
const emptyMessage = document.querySelector('[data-empty-chat]');
const connection = document.querySelector('[data-chat-status]');
let lastId = messageList.querySelector('[data-message-id]:last-child')?.dataset.messageId ?? '0';
let updating = false;

function appendMessage(message) {
    const messageItem = document.createElement('li');
    messageItem.className = message.mine ? 'message message-mine' : 'message';
    messageItem.dataset.messageId = String(message.id);

    const heading = document.createElement('div');
    heading.className = 'message-meta';
    const author = document.createElement('strong');
    author.textContent = message.mine ? 'Вы' : message.author;
    const time = document.createElement('span');
    time.textContent = message.time;
    heading.append(author, time);

    const body = document.createElement('p');
    body.textContent = message.text;
    messageItem.append(heading, body);
    messageList.append(messageItem);
    emptyMessage.hidden = true;
}

function scrollToLatest() {
    messageList.scrollTop = messageList.scrollHeight;
}

async function refreshChat() {
    if (updating || document.hidden) return;
    updating = true;
    try {
        const url = new URL(messageList.dataset.messageFeed, window.location.origin);
        url.searchParams.set('after', lastId);
        const response = await fetch(url, {cache: 'no-store', headers: {Accept: 'application/json'}});
        if (!response.ok || response.redirected) throw new Error('Chat unavailable');
        const messages = await response.json();
        const nearBottom = messageList.scrollHeight - messageList.scrollTop - messageList.clientHeight < 80;
        for (const message of messages) {
            appendMessage(message);
            lastId = String(message.id);
        }
        if (nearBottom && messages.length) scrollToLatest();
        connection.textContent = '';
    } catch {
        connection.textContent = 'Не удалось обновить чат. Попробуем снова.';
    } finally {
        updating = false;
    }
}

scrollToLatest();
window.setInterval(refreshChat, 4000);
document.addEventListener('visibilitychange', refreshChat);
