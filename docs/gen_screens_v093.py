import re, os, subprocess

REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
OUT = os.path.dirname(os.path.abspath(__file__))

def icon(name, color, size=30):
    s = open(os.path.join(REPO, 'res/drawable/ic_%s.xml' % name)).read()
    ds = re.findall(r'android:pathData="([^"]+)"', s)
    paths = ''.join('<path d="%s"/>' % d for d in ds)
    return '<svg viewBox="0 0 24 24" width="%d" height="%d" fill="%s">%s</svg>' % (size, size, color, paths)

CSS = '''
*{box-sizing:border-box;}
body{margin:0;background:#05070a;color:#E8EEF5;font-family:"Noto Sans CJK KR","Noto Sans KR","Malgun Gothic",Roboto,sans-serif;padding:22px 16px;}
.phone{width:412px;background:#0F141A;border:2px solid #26303a;border-radius:36px;padding:24px 16px 20px;box-shadow:0 18px 50px rgba(0,0,0,.6);}
.phone.simple{background:#000;}
.top{display:flex;align-items:center;gap:8px;margin:2px 0 0;}
.top h2{font-size:18px;font-weight:800;margin:0;flex:1;}
.mini{background:#18222D;border-radius:12px;height:40px;padding:0 10px;display:flex;align-items:center;font-size:12px;color:#8B97A3;font-weight:700;}
.mini.on{background:#38BDF8;color:#08121A;}
.gear{width:40px;height:40px;border-radius:12px;background:#18222D;display:flex;align-items:center;justify-content:center;}
.pill{margin-top:8px;background:#18222D;border-radius:18px;padding:10px 12px;font-size:13px;color:#6BDF9A;text-align:center;font-weight:600;}
.stats{margin-top:10px;background:#18222D;border-radius:16px;padding:12px 4px;display:flex;}
.stat{flex:1;text-align:center;}
.stat .v{font-size:17px;font-weight:800;margin-top:2px;}
.stat .l{font-size:11px;color:#8B97A3;margin-top:2px;}
.detail{font-size:12.5px;color:#8B97A3;line-height:1.5;margin-top:10px;white-space:pre-line;}
.detail.small{font-size:11.5px;margin:6px 2px 0;color:#98a6b3;}
.smallbtn{display:inline-block;background:#18222D;border-radius:6px;padding:7px 10px;font-size:12.5px;color:#E8EEF5;margin-top:8px;}
.temprow{display:flex;align-items:center;gap:6px;margin-top:12px;}
.temprow .lab{flex:1;font-size:15px;color:#38BDF8;padding-left:6px;}
.temprow .b{width:44px;background:#18222D;border-radius:6px;text-align:center;padding:8px 0;font-size:16px;}
.hint{font-size:11.5px;color:#8B97A3;margin:6px 2px 2px;}
.row{display:flex;gap:6px;margin-top:5px;}
.tile{flex:1;border-radius:14px;text-align:center;display:flex;flex-direction:column;align-items:center;justify-content:center;color:#E8EEF5;font-size:13px;line-height:1.25;}
.tile.act{border:3px solid #fff;filter:brightness(1.35);}
.tile .sub{font-size:11px;opacity:.9;margin-top:2px;}
.srow{display:flex;align-items:center;gap:8px;padding:5px 0;}
.srow .lbl{flex:1;font-size:14px;}
.srow .val{background:#18222D;border-radius:6px;padding:7px 10px;font-size:12.5px;min-width:78px;text-align:center;color:#E8EEF5;}
.sec{font-size:13.5px;color:#38BDF8;margin:14px 0 2px;font-weight:700;}
.diag{font-size:11.5px;color:#8B97A3;background:#18222D;border-radius:10px;padding:8px;line-height:1.5;margin-top:4px;}
.log{font-size:11.5px;color:#8B97A3;line-height:1.5;margin:6px 0 4px;white-space:pre-line;}
.logout{width:100%;margin-top:10px;padding:10px;text-align:center;background:#18222D;border-radius:6px;font-size:14px;}
.dialog{background:#1B2530;border-radius:18px;padding:16px 16px 10px;margin:14px 0;box-shadow:0 14px 40px rgba(0,0,0,.6);width:412px;}
.dialog .dt{font-size:17px;font-weight:700;margin-bottom:4px;}
.dialog .item{padding:11px 4px;font-size:14.5px;border-top:1px solid #263241;}
.dialog .msg{font-size:13px;color:#B9C5D0;padding:4px 0 8px;}
.dialog .acts{display:flex;justify-content:flex-end;gap:14px;padding-top:8px;font-size:14.5px;color:#38BDF8;font-weight:600;}
.notif{width:412px;background:#20262D;border-radius:22px;padding:14px 16px;margin:10px 0;color:#fff;box-shadow:0 10px 30px rgba(0,0,0,.5);}
.notif .h{font-size:12px;color:#9fb0c0;display:flex;gap:6px;}
.notif .t{font-size:15px;font-weight:800;margin-top:4px;}
.notif .b{font-size:14px;margin-top:2px;line-height:1.4;white-space:pre-line;}
.notif .act{margin-top:8px;display:inline-block;background:#2F3742;border-radius:14px;padding:6px 12px;font-size:12.5px;color:#8FC7FF;}
.statusbox{margin-top:10px;background:#18222D;border-radius:12px;padding:6px 8px 8px;}
.statusbox .stats{background:transparent;padding:4px 2px 2px;margin-top:0;}
.statusbox .stat .v{font-size:15px;}
.statusbox .stat .l{font-size:10px;}
'''

def page(body, width=444):
    return ('<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><style>%s</style></head><body>%s</body></html>'
            % (CSS, body))

def chrome_shot(html, out_png, w, h):
    html_path = os.path.join(OUT, '_tmp.html')
    open(html_path, 'w').write(html)
    subprocess.run(['google-chrome', '--headless=new', '--disable-gpu', '--no-sandbox',
                    '--hide-scrollbars', '--force-device-scale-factor=2',
                    '--window-size=%d,%d' % (w, h),
                    '--screenshot=' + out_png, 'file://' + html_path],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

def tile(icon_name, label, sub, bg, ic, simple=False, act=False, w=30):
    subhtml = '' if not sub else '<div class="sub">%s</div>' % sub
    h = 126 if simple else 104
    return ('<div class="tile%s" style="background:%s;height:%dpx;padding:6px 3px">%s<div style="margin-top:4px">%s</div>%s</div>'
            % (' act' if act else '', bg, h, icon(icon_name, ic, w), label, subhtml))

def stats():
    return ('<div class="stats">'
            '<div class="stat">%s<div class="v">잠김</div><div class="l">잠금</div></div>'
            '<div class="stat">%s<div class="v">36%%</div><div class="l">배터리</div></div>'
            '<div class="stat">%s<div class="v">145km</div><div class="l">주행가능</div></div>'
            '<div class="stat">%s<div class="v">21°</div><div class="l">실내</div></div>'
            '</div>') % (icon('lock', '#6BDF9A', 26), icon('battery_full', '#38BDF8', 26),
                         icon('route', '#38BDF8', 26), icon('thermostat', '#38BDF8', 26))

def grid_simple():
    rows = []
    r1 = [tile('directions_car','출차 준비','', '#1D4ED8','#FFFFFF', True, False, 34),
          tile('lock','하차 마무리','', '#3730A3','#FFFFFF', True, False, 34),
          tile('lock','닫고 잠금','', '#1B3B2C','#6BDF9A', True, False, 34)]
    r2 = [tile('lock','잠금','', '#1B3B2C','#6BDF9A', True, True, 34),
          tile('lock_open','잠금 해제','', '#1B3350','#7DD3FC', True, False, 34),
          tile('warning','비상등','', '#3A2A16','#FFB454', True, False, 34)]
    r3 = [tile('ac_unit','공조 켜기','', '#163A3F','#7DD3FC', True, False, 34),
          tile('power_settings_new','공조 끄기','', '#2A2F3A','#8B97A3', True, False, 34),
          tile('search','차 찾기','', '#15303A','#38BDF8', True, False, 34)]
    r4 = [tile('window','창문 닫기','', '#1D3A2F','#6BDF9A', True, False, 34),
          tile('luggage','트렁크 열기','', '#1B2B44','#38BDF8', True, False, 34),
          tile('luggage','트렁크 닫기','', '#1B2B44','#8B97A3', True, False, 34)]
    r5 = [tile('chair','운전석 시트','', '#18222D','#9DD6FF', True, False, 34),
          tile('chair','조수석 시트','', '#18222D','#9DD6FF', True, False, 34),
          tile('heat_pump','핸들 열선','', '#18222D','#FFB454', True, False, 34)]
    for row in (r1, r2, r3, r4, r5):
        rows.append('<div class="row">%s</div>' % ''.join(row))
    return '<div style="display:flex;flex-direction:column;gap:6px">%s</div>' % ''.join(rows)

def grid_normal():
    rows = []
    r1 = [tile('directions_car','출차 준비','해제+공조','#1D4ED8','#FFFFFF'),
          tile('lock','하차 마무리','공조끔+잠금','#3730A3','#FFFFFF'),
          tile('lock','닫고 잠금','창문+트렁크+잠금','#1B3B2C','#6BDF9A')]
    r2 = [tile('lock','잠금','문 잠금','#1B3B2C','#6BDF9A', act=True),
          tile('lock_open','잠금 해제','문 열기','#1B3350','#7DD3FC'),
          tile('warning','비상등','불 켜기','#3A2A16','#FFB454')]
    r3 = [tile('ac_unit','공조 켜기','22°C','#163A3F','#7DD3FC'),
          tile('power_settings_new','공조 끄기','STOP · 공조 정지','#2A2F3A','#8B97A3'),
          tile('search','차 찾기','불+경음','#15303A','#38BDF8')]
    r4 = [tile('window','창문 닫기','전체 창문','#1D3A2F','#6BDF9A'),
          tile('luggage','트렁크 열기','','#1B2B44','#38BDF8'),
          tile('luggage','트렁크 닫기','','#1B2B44','#8B97A3')]
    r5 = [tile('chair','운전석 시트','—','#18222D','#9DD6FF'),
          tile('chair','조수석 시트','—','#18222D','#9DD6FF'),
          tile('heat_pump','핸들 열선','꺼짐','#18222D','#FFB454')]
    for row in (r1, r2, r3, r4, r5):
        rows.append('<div class="row">%s</div>' % ''.join(row))
    return '<div style="display:flex;flex-direction:column;gap:6px">%s</div>' % ''.join(rows)

def main_screen(simple=False):
    header = ('<div class="top"><h2>씨라이언7 리모컨</h2><div class="mini%s">심플</div>'
              '<div class="gear">%s</div></div>') % (' on' if simple else '', icon('settings', '#8B97A3', 22))
    if simple:
        body = (header + grid_simple() +
                '<div class="statusbox">' + stats() +
                '<div class="detail small">문: 모두 닫힘 · 창문: 모두 닫힘\n공조: 꺼짐 (22°C) · 충전 중\n시트: 운전석 꺼짐 · 조수석 꺼짐 · 핸들 꺼짐\n최근 잠금 12:53 해제 12:40\n(13:05:10 기준)\n알림 1건 · 근접 자동: 문 잠금 (12:53)</div></div>'
                '<div class="detail" style="font-size:15px;margin-top:8px"></div>')
        cls = 'phone simple'
    else:
        body = (header +
                '<div class="pill">● 백그라운드 실행 중 · 근접 자동화 켜짐</div>' +
                stats() +
                '<div class="detail">문: 모두 닫힘 · 창문: 모두 닫힘\n공조: 꺼짐 (22°C) · 충전 중 · 5.9 kW\n시트: 운전석 꺼짐 · 조수석 꺼짐 · 핸들 꺼짐\n최근 잠금 12:53 해제 12:40\n(13:05:10 기준)\n알림 1건 · 근접 자동: 문 잠금 (12:53)</div>'
                '<div class="smallbtn">모든 자동 기능 정지</div>'
                '<div class="temprow">%s<div class="lab">공조 온도 22°C · 20분</div><div class="b">−</div><div class="b">+</div></div>'
                '<div class="hint">버튼을 길게 누르면 기능 변경·삭제</div>' % icon('ac_unit', '#38BDF8', 22) +
                grid_normal() +
                '<div class="detail" style="font-size:14px;margin-top:10px">하차 마무리 완료</div>')
        cls = 'phone'
    return '<div class="%s">%s</div>' % (cls, body)

def settings_screen():
    rows = [
        ('자동 상태 확인', '1분'), ('공조 온도', '22°C'), ('공조 지속 시간', '20분'), ('공조 공기', '실내 순환'),
        ('명령 전 확인', '꺼짐'), ('잠글 때 창문 닫기', '꺼짐'), ('잠그기 전 트렁크 닫기', '꺼짐'),
        ('심플 모드 (글자 크게·간단 화면)', '켜짐'), ('업데이트 (GitHub)', 'v0.9.3 확인'),
        ('버튼 배치 초기화', '초기화'), ('배터리 낮음 경고', '20% 이하'),
    ]
    prox = [('근접 자동화', '켜짐'), ('근접 시험 (알림만)', '켜짐'), ('내 차 블루투스', 'Sealion7-BLE'),
            ('열림 강도 (접근)', '-75 dBm'), ('잠김 강도 (이탈)', '-88 dBm'), ('접근 후 잠금 유예', '10초'),
            ('이탈 확인 시간', '1초'), ('신호 끊김 판정', '25초'), ('잠깐 자동 잠금 쉬기', '안 쉼'),
            ('접근 시 공조 켜기', '켜짐'), ('이탈 시 공조 끄기', '꺼짐')]
    notif = [('상시 알림 (백그라운드)', '켜짐'), ('상태 경고 (문·창문·배터리)', '켜짐'),
             ('잠금/해제 알림', '켜짐'), ('알림음', '켜짐'), ('배터리 최적화 예외', '허용됨'), ('계정 국가(서버)', '한국')]
    def srows(items):
        return ''.join('<div class="srow"><div class="lbl">%s</div><div class="val">%s</div></div>' % kv for kv in items)
    html = ('<div class="phone"><div class="top"><h2>설정</h2><div class="gear">%s</div></div>'
            '<div class="sec">기본</div>%s'
            '<div class="sec">근접 자동화 (BLE 워치키)</div>%s'
            '<div class="diag">근접 상태: 근접 (차 옆) · 마지막 신호 -77 dBm (2초 전)\n기준: 열림 -75 / 잠김 -88 dBm · 시험(알림만)\n백그라운드: 실행 중</div>'
            '<div class="sec">알림</div>%s'
            '<div class="sec">계정</div><div class="srow"><div class="lbl">최근 동작</div></div>'
            '<div class="log">13:05 근접: 스캔 시작 (AA:BB:CC:DD:EE:FF)\n13:04 근접 시험: 이탈 감지 — 실제라면 문 잠금 (조작 안 함)\n13:01 공조 켜기 완료</div>'
            '<div class="logout">로그아웃 (계정 정보 지우기)</div></div>'
            ) % (icon('settings', '#8B97A3', 22), srows(rows), srows(prox), srows(notif))
    return html

def dialogs_screen():
    d1 = ('<div class="dialog"><div class="dt">공조 켜기 버튼</div>'
          '<div class="item">공조 설정 (온도·지속·공기)</div>'
          '<div class="item">기능 변경</div><div class="item">이동 (자리 바꾸기)</div>'
          '<div class="item">삭제 (빈 칸으로)</div></div>')
    d2 = ('<div class="dialog"><div class="dt">공조 설정</div>'
          '<div class="msg"></div>'
          '<div class="srow"><div class="lbl">공조 온도</div><div class="val">−</div><div style="color:#38BDF8;font-weight:700">22°C</div><div class="val">+</div></div>'
          '<div class="srow"><div class="lbl">공조 지속 시간</div><div class="val">20분</div></div>'
          '<div class="srow"><div class="lbl">공조 공기</div><div class="val">실내 순환</div></div>'
          '<div class="acts"><div>닫기</div></div></div>')
    d3 = ('<div class="dialog"><div class="dt">출차 준비 구성</div>'
          '<div class="msg">넣을 기능을 체크로 고릅니다</div>'
          '<div class="item">☑ 잠금 해제 (문 열기)</div>'
          '<div class="item">☑ 공조 켜기 (시동 준비)</div>'
          '<div class="item">☐ 운전석 시트 열선 (강)</div>'
          '<div class="item">☐ 핸들 열선 켜기</div>'
          '<div class="acts"><div>취소</div><div>저장</div></div></div>')
    d4 = ('<div class="dialog"><div class="dt">이동할 자리 선택</div>'
          '<div class="item">1행 1열 — 출차 준비</div><div class="item">1행 2열 — 하차 마무리</div>'
          '<div class="item">1행 3열 — 비어 있음</div>'
          '<div class="item">2행 1열 — 잠금</div><div class="item">2행 2열 — (지금 자리)</div></div>')
    return d1 + d2 + d3 + d4

def notif_screen():
    status = ('<div class="notif"><div class="h">%s 씨라이언7 리모컨 · 오후 12:54</div>'
              '<div class="t">씨라이언7 리모컨</div>'
              '<div class="b">● 실행 중 · 잠김 · 36%% · 145km · 근접 자동화 켜짐 · 12:54 · 알림 1건\n근접 자동: 문 잠금 (12:53)</div>'
              '<div class="act">알림 지우기</div></div>') % icon('directions_car', '#000000', 18).replace('#000000', '#FFD54F')
    note = ('<div style="color:#8B97A3;font-size:12.5px;margin-top:10px;width:412px">알림은 별도 카드로 뜨지 않고 이 상시 알림 하나에 "알림 N건"과 마지막 내용이 합쳐집니다.</div>')
    return '<div style="padding:8px">%s%s</div>' % (status, note)

def shot(name, html, w, h):
    chrome_shot(page(html), os.path.join(OUT, name), w, h)

shot('093_main.png', main_screen(), 444, 1560)
shot('093_simple.png', main_screen(True), 444, 1280)
shot('093_settings.png', settings_screen(), 444, 2100)
shot('093_dialogs.png', dialogs_screen(), 444, 1750)
shot('093_notifications.png', notif_screen(), 444, 280)
print('screens done')
