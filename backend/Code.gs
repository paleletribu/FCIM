// Opere FCIM - backend Google Apps Script (Mk 2)
// 1) Crea un Foglio Google, Estensioni > Apps Script, incolla questo file.
// 2) Cambia PIN_CREATORE. 3) Distribuisci > Applicazione web > Esegui come: me, Accesso: Chiunque.
// 4) Copia l'URL (finisce con /exec) in opere.html alla riga API_URL.
var PIN_CREATORE = '0000';
var OPERE = [
 ['birgi','Opera Birgi','https://www.operabirgi.it'],
 ['montignoso','Opera Montignoso','https://www.operamontignoso.it'],
 ['villatroili','Opera Villa Troili','https://www.operavillatroili.it'],
 ['ostuni','Opera Ostuni','https://www.operaostuni.it'],
 ['forli','Opera Forlì','https://www.operaforli.it'],
 ['fatima','Opera Fatima','https://www.operafatima.pt'],
 ['aracaju','Opera Aracaju','https://www.operaaracaju.com.br']];
function sh_(n,h){var s=SpreadsheetApp.getActive(),x=s.getSheetByName(n);
 if(!x){x=s.insertSheet(n);x.appendRow(h);}return x;}
var H={Opere:['id','nome','sito','mail','pin'],Avvisi:['id','opere','titolo','testo','creato','autore'],
 Eventi:['id','opere','titolo','testo','data','ora','luogo','creato','autore'],
 Preghiere:['id','opere','titolo','testo','creato','autore']};
function rows_(n){var x=sh_(n,H[n]),v=x.getDataRange().getValues(),h=v.shift();
 return v.map(function(r){var o={};h.forEach(function(k,i){o[k]=(r[i] instanceof Date)?Utilities.formatDate(r[i],'Europe/Rome','yyyy-MM-dd'):String(r[i]);});return o;});}
function init_(){var x=sh_('Opere',H.Opere);if(x.getLastRow()<2)OPERE.forEach(function(o,i){x.appendRow([o[0],o[1],o[2],'',String(1111+i)]);});
 sh_('Avvisi',H.Avvisi);sh_('Eventi',H.Eventi);sh_('Preghiere',H.Preghiere);}
function out_(o){return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);}
function doGet(){init_();var op=rows_('Opere').map(function(o){return{id:o.id,nome:o.nome,sito:o.sito,mail:o.mail};});
 return out_({ok:1,opere:op,avvisi:rows_('Avvisi'),eventi:rows_('Eventi'),preghiere:rows_('Preghiere')});}
function who_(pin){pin=String(pin||'');if(pin===PIN_CREATORE)return{ruolo:'creatore',opera:'*'};
 var o=rows_('Opere').filter(function(r){return r.pin&&r.pin===pin;})[0];return o?{ruolo:'responsabile',opera:o.id}:null;}
function doPost(e){init_();var d=JSON.parse(e.postData.contents),w=who_(d.pin);
 if(d.action==='login')return out_(w?{ok:1,ruolo:w.ruolo,opera:w.opera}:{ok:0,err:'PIN errato'});
 if(!w)return out_({ok:0,err:'PIN errato'});
 var L=LockService.getScriptLock();L.waitLock(15000);
 try{
 if(d.action==='saveOpera'){if(w.ruolo!=='creatore')return out_({ok:0,err:'Non autorizzato'});
  var x=sh_('Opere',H.Opere),v=x.getDataRange().getValues();
  for(var i=1;i<v.length;i++)if(v[i][0]===d.opera.id){x.getRange(i+1,2,1,4).setValues([[d.opera.nome,d.opera.sito,d.opera.mail,d.opera.pin||v[i][4]]]);return out_({ok:1});}
  x.appendRow([d.opera.id,d.opera.nome,d.opera.sito,d.opera.mail,d.opera.pin||'']);return out_({ok:1});}
 var n={eventi:'Eventi',preghiere:'Preghiere',avvisi:'Avvisi'}[d.kind];if(!n)return out_({ok:0,err:'Tipo sconosciuto'});var x=sh_(n,H[n]),it=d.item||{};
 function ok_(opere){if(w.ruolo==='creatore')return true;return opere.split(',').every(function(q){return q===w.opera;});}
 if(d.action==='save'){if(!ok_(it.opere||''))return out_({ok:0,err:'Puoi pubblicare solo per la tua opera'});
  var v=x.getDataRange().getValues();
  function row(){return H[n].map(function(k){return k==='creato'?new Date().toISOString():k==='autore'?w.ruolo+':'+w.opera:(it[k]||'');});}
  if(it.id){for(var i=1;i<v.length;i++)if(v[i][0]===it.id){if(!ok_(String(v[i][1])))return out_({ok:0,err:'Non autorizzato'});
   x.getRange(i+1,1,1,H[n].length).setValues([row()]);return out_({ok:1,id:it.id});}}
  it.id=Utilities.getUuid().slice(0,8);x.appendRow(row());return out_({ok:1,id:it.id});}
 if(d.action==='del'){var v=x.getDataRange().getValues();
  for(var i=1;i<v.length;i++)if(v[i][0]===d.id){if(!ok_(String(v[i][1])))return out_({ok:0,err:'Non autorizzato'});x.deleteRow(i+1);return out_({ok:1});}
  return out_({ok:0,err:'Non trovato'});}
 }finally{L.releaseLock();}
 return out_({ok:0,err:'Azione sconosciuta'});}
