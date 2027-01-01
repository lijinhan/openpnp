'use strict';
const $ = id => document.getElementById(id);
const text = (id, value) => { $(id).textContent = value; };
const shape = {rect:'矩形料盒',round:'圆形料盒',tray:'分格料盘',pcb:'电路板'};
const run = {Stopped:'作业未运行',Running:'作业运行中',Paused:'已暂停',Pausing:'正在暂停',Stopping:'正在停止'};
const form = $('itemForm'), field = name => form.elements.namedItem(name);
let data, view = 'angle', snapshot, picture, polling, pending = false, version = 0, editor;
function notice(value) {
    text('message', value);
    $('message').hidden = !value;
}
function reset() {
    version++;
    clearInterval(polling);
    polling = null;
    if ($('editor').open) $('editor').close();
    $('desk').hidden = $('logout').hidden = true;
    $('login').hidden = false;
    text('link','尚未连接');
    $('link').classList.remove('live');
    data = snapshot = null;
    $('picture').hidden = true;
    $('picture').removeAttribute('src');
    if (picture) URL.revokeObjectURL(picture);
}
async function api(name, body) {
    const options = {headers:{'X-Studio':'1'},cache:'no-store',signal:AbortSignal.timeout(6500)};
    if (body) {
        options.method = 'POST';
        options.headers['Content-Type'] = 'application/x-www-form-urlencoded';
        options.body = new URLSearchParams(body).toString();
    }
    const response = await fetch('/api/'+name, options);
    if (response.status === 401) reset();
    if (!response.ok) {
        const info = await response.json();
        throw new Error(info.error || '请求失败');
    }
    return response.headers.get('Content-Type') === 'image/png' ? response.blob() : response.json();
}
function failure(error) {
    const lost = error.name === 'TimeoutError' || error instanceof TypeError;
    const msg = lost ? '连接中断，请检查工作台和网络。恢复连接后请核对布局。' : error.message;
    if (data && (lost || !$('editor').open)) {
        text('link','等待重连');
        $('link').classList.remove('live');
        text('machine','状态未知');
        text('feedback','位置未知');
        for (const id of ['detail','activity','progress','page']) text(id,'—');
        $('desk').querySelectorAll('button').forEach(b => { b.disabled = b.id !== 'refresh'; });
    }
    if ($('editor').open) text('issue',msg);
    else notice(msg);
}
async function image(state, force) {
    const key = JSON.stringify([state.revision, state.checks, view]);
    if (!force && snapshot === key) return;
    snapshot = key;
    $('picture').hidden = true;
    text('loading','正在生成台面图…');
    try {
        const blob = await api(view);
        if (snapshot !== key) return;
        if (picture) URL.revokeObjectURL(picture);
        picture = URL.createObjectURL(blob);
        $('picture').src = picture;
        $('picture').hidden = false;
        text('loading','');
    } catch (error) {
        if (snapshot === key) {
            snapshot = null;
            text('loading','台面图暂不可用');
        }
    }
}
function show(state, force = false) {
    const changed = !data || data.revision !== state.revision;
    data = state;
    $('login').hidden = true;
    $('desk').hidden = $('logout').hidden = false;
    $('link').classList.add('live');
    text('link','已连接');
    text('access',state.edit ? '工作台操作' : '仅查看');
    text('machine',state.enabled ? (state.busy ? '设备忙' : '设备已启用') : '未启用');
    text('activity',run[state.run] || '状态未知');
    text('job',state.job);
    text('progress',state.progress);
    text('feedback',state.position);
    text('detail',state.detail);
    text('page','当前 · '+state.page);
    text('lock',state.blocked);
    const writable = state.edit && !state.blocked;
    if (!$('pageList').childElementCount) {
        for (const page of state.pages) {
            const button = document.createElement('button');
            button.textContent = page;
            button.onclick = () => send('page',{page});
            $('pageList').append(button);
        }
    }
    for (const button of $('pageList').children) {
        button.disabled = !writable;
        button.setAttribute('aria-pressed',String(button.textContent === state.page));
    }
    for (const id of ['top','angle']) {
        $(id).setAttribute('aria-pressed',String(id === view));
        $(id).disabled = false;
        $(id).title = writable ? '同步调整桌面视角' : '仅调整本页预览';
    }
    text('count',state.items.length+' / 80');
    if (changed) {
        $('items').replaceChildren();
        if (!state.items.length) $('items').textContent = '暂无物件，可载入已保存的布局。';
        state.items.forEach((item,index) => {
            const button = document.createElement('button');
            button.textContent = item.name;
            const line = document.createElement('span');
            line.textContent = shape[item.shape]+'　'+item.width+' × '+item.depth+' mm';
            button.append(line);
            button.onclick = () => openEditor(index);
            $('items').append(button);
        });
    }
    $('items').querySelectorAll('button').forEach(b => { b.disabled = !writable; });
    $('add').disabled = !writable || state.items.length >= 80;
    $('save').disabled = !writable || !state.dirty;
    $('load').disabled = !writable || !state.saved || state.dirty;
    text('dirty',state.dirty ? '有未保存的修改，请先核对物件。' : '与桌面同步 · 布局仅用于标注');
    $('checks').replaceChildren();
    for (const [name,value] of state.checks) {
        const term = document.createElement('dt'), detail = document.createElement('dd');
        term.textContent = name;
        detail.textContent = value;
        $('checks').append(term,detail);
    }
    image(state,force);
}
async function refresh(force = false) {
    if (pending || $('editor').open) return;
    const stamp = ++version;
    try {
        const state = await api('state');
        if (stamp !== version) return;
        if (force || !$('link').classList.contains('live')) notice('');
        show(state,force);
        if (!polling) polling = setInterval(() => { if (!document.hidden) refresh(); }, 3000);
    } catch (error) {
        if (stamp === version || force) failure(error);
    }
}
async function send(command, fields = {}) {
    if (pending || !data || !data.edit || data.blocked) return;
    pending = true;
    ++version;
    try {
        const state = await api('action',{command, revision:data.revision,...fields});
        if ($('editor').open) $('editor').close();
        notice('');
        show(state);
    } catch (error) {
        failure(error);
    } finally {
        pending = false;
    }
}
function dimensions() {
    const tray = field('shape').value === 'tray';
    for (const key of ['rows','columns']) {
        field(key).parentElement.hidden = !tray;
        field(key).disabled = !tray;
    }
    field('depth').disabled = field('shape').value === 'round';
}
function openEditor(index) {
    ++version;
    editor = {index,revision:data.revision};
    const item = data.items[index] || {name:'',shape:'rect',width:60,depth:35,height:6,rotation:0,columns:3,rows:2};
    form.reset();
    for (const [key,value] of Object.entries(item)) field(key).value = value;
    text('dialogTitle',index < 0 ? '添加台面物件' : '编辑台面物件');
    text('issue','');
    $('remove').hidden = index < 0;
    dimensions();
    $('editor').showModal();
}
field('shape').onchange = dimensions;
$('add').onclick = () => openEditor(-1);
$('cancel').onclick = () => { $('editor').close(); refresh(); };
form.onsubmit = e => {
    e.preventDefault();
    const fields = Object.fromEntries(new FormData(form));
    if (fields.shape === 'round') fields.depth = fields.width;
    send('update',{...fields,...editor});
};
$('remove').onclick = () => {
    if (confirm('从桌面布局中移除此物件？')) send('remove',{...editor,confirm:'yes'});
};
$('load').onclick = () => send('load');
$('save').onclick = () => {
    if (confirm('将当前物件保存到本机虚拟布局文件？已有布局会被覆盖。')) send('save',{confirm:'yes'});
};
for (const id of ['top','angle']) $(id).onclick = () => {
    if (pending) return;
    view = id;
    if (data.edit && !data.blocked) send(id);
    else show(data);
};
$('refresh').onclick = () => refresh(true);
$('pair').onsubmit = async e => {
    e.preventDefault();
    if (pending) return;
    pending = true;
    try {
        await api('pair',{code:$('code').value});
        $('code').value = '';
        pending = false;
        await refresh(true);
    } catch (error) {
        failure(error);
    } finally {
        pending = false;
    }
};
$('logout').onclick = async () => {
    try {
        await api('logout',{logout:1});
        reset();
        notice('已断开此浏览器的访问。');
    } catch (error) {
        failure(error);
    }
};
document.addEventListener('visibilitychange', () => { if (!document.hidden && data) refresh(true); });
reset();
refresh();
