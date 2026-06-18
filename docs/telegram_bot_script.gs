// ============================
// 숙제시계 알림봇 - Google Apps Script
// 이 파일은 Google Apps Script(https://script.google.com)에 배포합니다.
// ============================

const BOT_TOKEN = '여기에_봇토큰_입력';
const TELEGRAM_API = `https://api.telegram.org/bot${BOT_TOKEN}`;
const SHEET_NAME = 'pairings';

// ============================
// Google Sheets를 DB로 사용
// ============================
function getSheet() {
  let ss;
  try {
    ss = SpreadsheetApp.getActiveSpreadsheet();
  } catch (e) {
    // Ignore error in standalone script
  }
  
  if (!ss) {
    const props = PropertiesService.getScriptProperties();
    const sheetId = props.getProperty('SHEET_ID');
    if (sheetId) {
      try {
        ss = SpreadsheetApp.openById(sheetId);
      } catch (e) {
        ss = SpreadsheetApp.create('HomeworkClock_DB');
        props.setProperty('SHEET_ID', ss.getId());
      }
    } else {
      ss = SpreadsheetApp.create('HomeworkClock_DB');
      props.setProperty('SHEET_ID', ss.getId());
    }
  }

  let sheet = ss.getSheetByName(SHEET_NAME);
  if (!sheet) {
    sheet = ss.insertSheet(SHEET_NAME);
    sheet.appendRow(['pairingCode', 'chatId', 'studentId', 'createdAt', 'status']);
  }
  return sheet;
}

// ============================
// 텔레그램 메시지 수신 (getUpdates 폴링 방식)
// GAS 웹훅(doPost)은 302 리다이렉트 문제로 텔레그램과 호환되지 않으므로
// 시간 기반 트리거로 이 함수를 1분마다 호출합니다.
// ============================
function pollUpdates() {
  const props = PropertiesService.getScriptProperties();
  const lastUpdateId = parseInt(props.getProperty('LAST_UPDATE_ID') || '0');
  
  try {
    const response = UrlFetchApp.fetch(`${TELEGRAM_API}/getUpdates?offset=${lastUpdateId + 1}&timeout=0`);
    const data = JSON.parse(response.getContentText());
    
    if (!data.ok || !data.result || data.result.length === 0) return;
    
    let maxId = lastUpdateId;
    for (const update of data.result) {
      if (update.update_id > maxId) maxId = update.update_id;
      
      const message = update.message;
      if (!message || !message.text) continue;
      
      const chatId = message.chat.id;
      const text = message.text.trim();
      
      processMessage(chatId, text);
    }
    
    props.setProperty('LAST_UPDATE_ID', String(maxId));
  } catch (err) {
    Logger.log('pollUpdates Error: ' + err.message);
  }
}

// ============================
// 메시지 처리 로직
// ============================
function processMessage(chatId, text) {
  let pairingCode = null;
  if (text.startsWith('/start')) {
    const parts = text.split(' ');
    pairingCode = parts.length > 1 ? parts[1].toUpperCase() : null;
  } else if (/^[a-zA-Z0-9]{6}$/.test(text)) {
    pairingCode = text.toUpperCase();
  }

  if (pairingCode) {
    const sheet = getSheet();
    const data = sheet.getDataRange().getValues();
    let matched = false;
    let alreadyConnected = false;

    for (let i = 1; i < data.length; i++) {
      if (data[i][0] === pairingCode) {
        if (data[i][4] === 'pending') {
          sheet.getRange(i + 1, 2).setValue(String(chatId));
          sheet.getRange(i + 1, 5).setValue('connected');
          matched = true;
          break;
        } else if (data[i][4] === 'connected') {
          alreadyConnected = true;
          break;
        }
      }
    }

    if (matched) {
      sendTelegram(chatId,
        '✅ 연결이 완료되었습니다!\n\n' +
        '이제부터 자녀의 숙제 활동 알림을\n' +
        '이 채팅으로 받으실 수 있습니다.\n\n' +
        '📚 숙제시계 알림봇'
      );
    } else if (alreadyConnected) {
      // 중복 요청 무시
    } else {
      sendTelegram(chatId,
        '⚠️ 유효하지 않은 연결 코드입니다.\n' +
        '자녀의 앱에서 6자리 새 연결 코드를 생성해 주세요.'
      );
    }
  } else {
    sendTelegram(chatId,
      '👋 안녕하세요! 숙제시계 알림봇입니다.\n\n' +
      '자녀의 앱 화면에 표시된 6자리 연결 코드를\n' +
      '이곳 채팅방에 그대로 직접 입력해 주세요!\n\n' +
      '✍️ 입력 예시: 9YVGHK'
    );
  }
}

// ============================
// 학생 앱에서 호출하는 API (GET)
// ============================
function doGet(e) {
  const action = e.parameter.action;

  if (action === 'createPairing') {
    const studentId = e.parameter.studentId;
    const code = generateCode();
    const sheet = getSheet();
    sheet.appendRow([code, '', studentId, new Date().toISOString(), 'pending']);
    return jsonResponse({ success: true, pairingCode: code });
  }

  if (action === 'checkPairing') {
    const code = e.parameter.code;
    const sheet = getSheet();
    const data = sheet.getDataRange().getValues();
    for (let i = 1; i < data.length; i++) {
      if (data[i][0] === code) {
        return jsonResponse({ success: true, status: data[i][4], chatId: data[i][1] });
      }
    }
    return jsonResponse({ success: false, error: 'not_found' });
  }

  if (action === 'getConnections') {
    const studentId = e.parameter.studentId;
    const sheet = getSheet();
    const data = sheet.getDataRange().getValues();
    const connections = [];
    for (let i = 1; i < data.length; i++) {
      if (data[i][2] === studentId && data[i][4] === 'connected') {
        connections.push(data[i][1]);
      }
    }
    return jsonResponse({ success: true, connections: connections });
  }

  if (action === 'sendMessage') {
    const chatId = e.parameter.chatId;
    const message = e.parameter.message;
    if (chatId && message) {
      return jsonResponse(sendTelegram(chatId, message));
    }
    return jsonResponse({ success: false, error: 'missing_params' });
  }

  if (action === 'sendReport') {
    const chatId = e.parameter.chatId;
    const subject = e.parameter.subject || '';
    const score = e.parameter.score || '0';
    const totalMinutes = e.parameter.totalMinutes || '0';
    if (chatId) {
      const report =
        `📊 오늘의 집중도 리포트\n\n` +
        `📚 과목: ${subject}\n` +
        `🎯 평균 집중도: ${score}점\n` +
        `⏱ 총 학습시간: ${totalMinutes}분\n\n` +
        `숙제시계 알림봇`;
      return jsonResponse(sendTelegram(chatId, report));
    }
    return jsonResponse({ success: false, error: 'missing_params' });
  }

  if (action === 'removeConnection') {
    const studentId = e.parameter.studentId;
    const chatId = e.parameter.chatId;
    if (studentId && chatId) {
      const sheet = getSheet();
      const data = sheet.getDataRange().getValues();
      for (let i = 1; i < data.length; i++) {
        if (data[i][2] === studentId && String(data[i][1]) === String(chatId)) {
          sheet.deleteRow(i + 1);
          break;
        }
      }
      return jsonResponse({ success: true });
    }
    return jsonResponse({ success: false, error: 'missing_params' });
  }

  return jsonResponse({ success: false, error: 'unknown_action' });
}

// ============================
// 학생 앱에서 호출하는 사진 전송 API (POST)
// sendPhoto는 쿼리스트링으로 base64 이미지를 보낼 수 없어 doPost로 받는다.
// ============================
function doPost(e) {
  try {
    const body = JSON.parse(e.postData.contents);
    if (body.action === 'sendPhoto') {
      const result = sendTelegramPhoto(body.chatId, body.caption || '', body.imageData);
      return jsonResponse(result);
    }
    return jsonResponse({ success: false, error: 'unknown_action' });
  } catch (err) {
    return jsonResponse({ success: false, error: 'bad_request' });
  }
}

// ============================
// 유틸리티
// ============================
function sendTelegram(chatId, text) {
  const response = UrlFetchApp.fetch(`${TELEGRAM_API}/sendMessage`, {
    method: 'post',
    contentType: 'application/json',
    payload: JSON.stringify({ chat_id: chatId, text: text }),
    muteHttpExceptions: true
  });
  const data = JSON.parse(response.getContentText());
  if (data.ok) return { success: true };
  if (data.error_code === 403) return { success: false, error: 'blocked_by_user' };
  return { success: false, error: data.description || 'telegram_error' };
}

// base64 JPEG을 multipart로 텔레그램 sendPhoto에 전송한다.
// 텔레그램 sendPhoto는 base64를 직접 받지 못하므로 Blob(multipart)로 보낸다.
function sendTelegramPhoto(chatId, caption, imageData) {
  if (!chatId || !imageData) {
    return { success: false, error: 'missing_params' };
  }
  const blob = Utilities.newBlob(
    Utilities.base64Decode(imageData), 'image/jpeg', 'chart.jpg'
  );
  const response = UrlFetchApp.fetch(`${TELEGRAM_API}/sendPhoto`, {
    method: 'post',
    payload: { chat_id: String(chatId), caption: caption, photo: blob },
    muteHttpExceptions: true
  });
  const data = JSON.parse(response.getContentText());
  if (data.ok) return { success: true };
  // 봇 차단(403) 시 앱이 해당 연결을 차단 처리하도록 신호를 보낸다.
  if (data.error_code === 403) return { success: false, error: 'blocked_by_user' };
  return { success: false, error: data.description || 'telegram_error' };
}

function generateCode() {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let code = '';
  for (let i = 0; i < 6; i++) {
    code += chars.charAt(Math.floor(Math.random() * chars.length));
  }
  return code;
}

function jsonResponse(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}

// ============================
// 초기 설정 (최초 1회 실행)
// ============================

// 1. 웹훅 삭제 (getUpdates 폴링으로 전환하므로 웹훅 해제 필요)
function deleteWebhook() {
  const response = UrlFetchApp.fetch(`${TELEGRAM_API}/deleteWebhook`);
  Logger.log(response.getContentText());
}

// 2. 폴링 트리거 설치 (1분마다 pollUpdates 실행)
function installTrigger() {
  // 기존 트리거 모두 삭제
  const triggers = ScriptApp.getProjectTriggers();
  for (const trigger of triggers) {
    ScriptApp.deleteTrigger(trigger);
  }
  // 1분마다 pollUpdates 실행
  ScriptApp.newTrigger('pollUpdates')
    .timeBased()
    .everyMinutes(1)
    .create();
  Logger.log('pollUpdates 트리거가 설치되었습니다. 1분마다 실행됩니다.');
}
