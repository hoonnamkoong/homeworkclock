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
        // If sheet was deleted, create new one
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
// 텔레그램 웹훅 수신 (부모가 /start 누를 때)
// ============================
function doPost(e) {
  try {
    const update = JSON.parse(e.postData.contents);
    const message = update.message;
    if (!message || !message.text) return ContentService.createTextOutput('ok');

    const chatId = message.chat.id;
    const text = message.text.trim();

    if (text.startsWith('/start')) {
      const parts = text.split(' ');
      const pairingCode = parts.length > 1 ? parts[1] : null;

      if (pairingCode) {
        const sheet = getSheet();
        const data = sheet.getDataRange().getValues();
        let matched = false;

        for (let i = 1; i < data.length; i++) {
          if (data[i][0] === pairingCode && data[i][4] === 'pending') {
            sheet.getRange(i + 1, 2).setValue(String(chatId));
            sheet.getRange(i + 1, 5).setValue('connected');
            matched = true;
            break;
          }
        }

        if (matched) {
          sendTelegram(chatId,
            '✅ 연결이 완료되었습니다!\n\n' +
            '이제부터 자녀의 숙제 활동 알림을\n' +
            '이 채팅으로 받으실 수 있습니다.\n\n' +
            '📚 숙제시계 알림봇'
          );
        } else {
          sendTelegram(chatId,
            '⚠️ 유효하지 않은 연결 코드입니다.\n' +
            '자녀의 앱에서 새 연결 링크를 받아주세요.'
          );
        }
      } else {
        sendTelegram(chatId,
          '👋 숙제시계 알림봇입니다.\n\n' +
          '자녀의 앱에서 [부모님 연결] 버튼을 눌러\n' +
          '전송된 링크를 통해 접속해주세요.'
        );
      }
    }
  } catch (err) {
    Logger.log('Error: ' + err.message);
  }

  return ContentService.createTextOutput('ok');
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
        connections.push(data[i][1]); // return chatIds
      }
    }
    return jsonResponse({ success: true, connections: connections });
  }

  if (action === 'sendMessage') {
    const studentId = e.parameter.studentId;
    const message = e.parameter.message;
    if (studentId && message) {
      const sheet = getSheet();
      const data = sheet.getDataRange().getValues();
      let count = 0;
      for (let i = 1; i < data.length; i++) {
        if (data[i][2] === studentId && data[i][4] === 'connected') {
          sendTelegram(data[i][1], message);
          count++;
        }
      }
      return jsonResponse({ success: true, sentCount: count });
    }
    return jsonResponse({ success: false, error: 'missing_params' });
  }

  if (action === 'sendReport') {
    const studentId = e.parameter.studentId;
    const subject = e.parameter.subject || '';
    const score = e.parameter.score || '0';
    const totalMinutes = e.parameter.totalMinutes || '0';
    if (studentId) {
      const report =
        `📊 오늘의 집중도 리포트\n\n` +
        `📚 과목: ${subject}\n` +
        `🎯 평균 집중도: ${score}점\n` +
        `⏱ 총 학습시간: ${totalMinutes}분\n\n` +
        `숙제시계 알림봇`;
        
      const sheet = getSheet();
      const data = sheet.getDataRange().getValues();
      let count = 0;
      for (let i = 1; i < data.length; i++) {
        if (data[i][2] === studentId && data[i][4] === 'connected') {
          sendTelegram(data[i][1], report);
          count++;
        }
      }
      return jsonResponse({ success: true, sentCount: count });
    }
    return jsonResponse({ success: false, error: 'missing_params' });
  }

  return jsonResponse({ success: false, error: 'unknown_action' });
}

// ============================
// 유틸리티
// ============================
function sendTelegram(chatId, text) {
  UrlFetchApp.fetch(`${TELEGRAM_API}/sendMessage`, {
    method: 'post',
    contentType: 'application/json',
    payload: JSON.stringify({ chat_id: chatId, text: text })
  });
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

// 웹훅 등록 (최초 1회 실행)
function setWebhook() {
  const webAppUrl = '여기에_배포된_웹앱_URL_입력';
  const response = UrlFetchApp.fetch(`${TELEGRAM_API}/setWebhook?url=${webAppUrl}`);
  Logger.log(response.getContentText());
}
