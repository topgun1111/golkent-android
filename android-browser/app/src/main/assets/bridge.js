(() => {
  if (window.top !== window || window.__golkentInstalled || !window.GolkentNative) return;
  window.__golkentInstalled = true;
  let next = 0;
  const pending = new Map();
  const bridge = window.GolkentNative;
  bridge.onmessage = e => {
    try { const m = JSON.parse(e.data), p = pending.get(m.id); if (!p) return;
      pending.delete(m.id); clearTimeout(p.timer); m.ok ? p.resolve(m.data) : p.reject(new Error(m.error || 'İşlem başarısız'));
    } catch (_) {}
  };
  function send(action, data = {}) {
    return new Promise((resolve, reject) => {
      const id = String(++next);
      const timer = setTimeout(() => { pending.delete(id); reject(new Error('İşlem zaman aşımına uğradı')); }, action === 'folderChoose' ? 300000 : 30000);
      pending.set(id, {resolve, reject, timer});
      try { bridge.postMessage(JSON.stringify({...data, action, id})); }
      catch(e) { clearTimeout(timer); pending.delete(id); reject(e); }
    });
  }
  let exporting = false;
  async function save(a) {
    if (exporting) { alert('Bir indirme devam ediyor.'); return; }
    exporting = true;
    try {
      // Initiate fetch synchronously before website revokes its object URL.
      const response = await fetch(a.href);
      if (!response.ok) throw new Error('Dosya okunamadı');
      const blob = await response.blob();
      await send('begin', {name:a.download || 'dosya', mime:blob.type || 'application/octet-stream', size:blob.size});
      for (let offset=0; offset<blob.size; offset+=49152) {
        const arr = new Uint8Array(await blob.slice(offset,offset+49152).arrayBuffer());
        let str = ''; for(let i=0;i<arr.length;i++) str += String.fromCharCode(arr[i]);
        await send('chunk', {data:btoa(str)});
      }
      await send('finish');
    } catch(e) { try {await send('abort')} catch(_){} alert('İndirme hatası: '+e.message); }
    finally { exporting = false; }
  }
  const eligible = a => a && a.hasAttribute('download') && /^(blob:|data:)/i.test(a.href);
  document.addEventListener('click', e => {
    const a = e.target instanceof Element ? e.target.closest('a') : null;
    if (eligible(a)) { e.preventDefault(); e.stopImmediatePropagation(); void save(a); }
  }, true);
  const nativeClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function() {
    if (eligible(this)) { void save(this); return; } return nativeClick.call(this);
  };
  // SAF folder fallback: the website receives normal File objects with relative paths.
  let choosingFolder = false;
  async function selectFolder(input) {
    if (choosingFolder) { alert('Bir klasör seçimi devam ediyor.'); return; }
    choosingFolder = true;
    try {
      const entries = await send('folderChoose');
      if (!Array.isArray(entries) || !entries.length || !input.isConnected) throw new Error('Klasör seçimi tamamlanamadı');
      const transfer = new DataTransfer();
      for (let i=0; i<entries.length; i++) {
        const entry=entries[i], chunks=[];
        let size=0;
        for (;;) {
          const part=await send('folderRead',{index:i});
          const str=atob(part.chunk), bytes=new Uint8Array(str.length);
          for(let j=0;j<str.length;j++)bytes[j]=str.charCodeAt(j);
          size+=bytes.length;
          if(size>entry.size || (!part.eof&&!bytes.length))throw new Error('Dosya boyutu hatalı');
          chunks.push(bytes);
          if(part.eof)break;
        }
        if(size!==entry.size)throw new Error('Dosya eksik');
        transfer.items.add(new File(chunks,entry.name,{type:entry.mime}));
      }
      input.files=transfer.files;
      if(input.files.length!==entries.length)throw new Error('Klasör dosyaları seçilemedi');
      for(let i=0;i<entries.length;i++){
        Object.defineProperty(input.files[i],'webkitRelativePath',{value:entries[i].path});
        if(input.files[i].webkitRelativePath!==entries[i].path)throw new Error('Klasör yolu desteklenmiyor');
      }
      input.dispatchEvent(new Event('input',{bubbles:true}));
      input.dispatchEvent(new Event('change',{bubbles:true}));
    }catch(e){
      input.value='';
      if(!/iptal/i.test(e.message))alert('Klasör seçimi: '+e.message);
    }finally{
      try{await send('folderEnd')}catch(_){}
      choosingFolder=false;
    }
  }
  function folderInput(input){return input instanceof HTMLInputElement && input.type==='file' && input.hasAttribute('webkitdirectory');}
  document.addEventListener('click',e=>{
    if(folderInput(e.target)){e.preventDefault();e.stopImmediatePropagation();void selectFolder(e.target);}
  },true);
  const inputClick=HTMLInputElement.prototype.click;
  HTMLInputElement.prototype.click=function(){
    if(folderInput(this)){void selectFolder(this);return;}
    return inputClick.call(this);
  };
  window.print = () => { send('print').catch(e => alert(e.message)); };
  // Clipboard fallback for WebViews where async clipboard is absent or rejects.
  const clipboard = navigator.clipboard;
  const fallback = text => send('copy', {text:String(text)});
  const writeText = async text => {
    if (clipboard && originalWriteText) {
      try { await originalWriteText(text); return; } catch (_) {}
    }
    return fallback(text);
  };
  const originalWriteText = clipboard && clipboard.writeText ? clipboard.writeText.bind(clipboard) : null;
  const write = async items => {
    for (const item of items) if (item.types.includes('text/plain')) {
      return writeText(await (await item.getType('text/plain')).text());
    }
    throw new Error('Yalnızca metin kopyalanabilir');
  };
  try {
    if (clipboard) {
      Object.defineProperty(clipboard,'writeText',{value:writeText, configurable:true});
      Object.defineProperty(clipboard,'write',{value:write, configurable:true});
    } else {
      Object.defineProperty(navigator,'clipboard',{value:{writeText,write},configurable:true});
    }
  } catch(_) {}
})();
