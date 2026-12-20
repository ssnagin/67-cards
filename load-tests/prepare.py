#!/usr/bin/env python3
"""Prepare private credentials locally; provision only when explicitly requested."""
import json
import os
import secrets
import sys
import urllib.error
import urllib.request
import urllib.parse
import uuid
from pathlib import Path

FIXTURE = Path('fixture.json')
ENV = Path('local.env')

def save(path, content):
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, 'w', encoding='utf-8') as out:
        out.write(content)
    os.chmod(path, 0o600)

def persist(data):
    save(FIXTURE, json.dumps(data, ensure_ascii=False, indent=2) + '\n')

def call(method, path, body=None, token=None):
    base = os.environ.get('BASE_URL', '').rstrip('/')
    if not base.startswith('https://'):
        # Plain HTTP is permitted only for an explicitly local test backend.
        try:
            url = urllib.parse.urlsplit(base)
            local = (url.scheme == 'http' and url.hostname in ('localhost', '127.0.0.1', '::1')
                     and url.username is None and url.password is None and url.port is not None)
        except ValueError:
            local = False
        if not local:
            raise SystemExit('BASE_URL должен использовать https:// или локальный http:// с портом')
    headers = {'Content-Type': 'application/json', 'User-Agent': '67cards-load-test/1.0'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(base + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as response:
            # The batch operation returns a large body that is not needed here.
            if path.endswith('/cards/batch'):
                return None
            raw = response.read()
            return json.loads(raw) if raw else None
    except urllib.error.HTTPError as error:
        raise SystemExit(f'{method} {path}: HTTP {error.code}; остановлено. Проверьте конфигурацию и журнал backend.')
    except urllib.error.URLError as error:
        raise SystemExit(f'Нет соединения с API: {error.reason}')

def login(user):
    return call('POST', '/api/auth/login', {'email': user['email'], 'password': user['password']})['accessToken']

def init():
    if FIXTURE.exists() or ENV.exists():
        raise SystemExit('fixture.json или local.env уже существует; файлы не перезаписаны.')
    tag = secrets.token_hex(6)
    def user(label):
        return {'email': f'load-{tag}-{label}@example.invalid', 'password': secrets.token_urlsafe(24)}
    data = {'editor': user('editor'), 'rooms': [user(f'host{i}') for i in range(1, 5)]}
    persist(data)
    save(ENV, 'BASE_URL=https://backend-ssnagin.ssngn.ru/67-cards\nGRAFANA_PASSWORD=' + secrets.token_urlsafe(24) + '\n')
    print('Созданы fixture.json и local.env с правами 600. Никаких запросов не отправлено.')

def provision():
    data = json.loads(FIXTURE.read_text(encoding='utf-8'))
    for i, user in enumerate([data['editor']] + data['rooms']):
        if not user.get('registered'):
            call('POST', '/api/auth/register', {'email': user['email'], 'username': f'Load test {i}', 'password': user['password']})
            user['registered'] = True
            persist(data)
        token = login(user)
        if i == 0:
            continue
        if not user.get('deckId'):
            result = call('POST', '/api/decks', {'title': f'Нагрузочный тест {i}', 'type': 'QUIZ', 'isPublic': False}, token)
            user['deckId'] = result['id']
            persist(data)
        if not user.get('cardsCreated'):
            cards = [{'front': {'blocks': [{'type': 'text', 'content': f'Тестовый вопрос {n}'}]},
                      'back': {'blocks': [{'type': 'text', 'content': 'Тестовый ответ'}]},
                      'quizOptions': ['Да', 'Нет'], 'correctOption': 0} for n in range(1, 41)]
            call('POST', f"/api/decks/{user['deckId']}/cards/batch", {'cards': cards}, token)
            user['cardsCreated'] = True
            persist(data)
        if not user.get('eventId'):
            user['eventId'] = str(uuid.uuid4())
            persist(data)
        if not user.get('published'):
            stage = {'id': str(uuid.uuid4()), 'type': 'QUIZ', 'title': 'Тестовая викторина',
                     'deckId': user['deckId'], 'quiz': {'seconds': 30, 'points': 100, 'speedBonus': 0, 'wrongPenalty': 0}}
            draft = call('PUT', f"/api/events/{user['eventId']}", {'title': f'Нагрузочный тест {i}', 'revision': 0, 'stages': [stage]}, token)
            call('POST', f"/api/events/{user['eventId']}/publish", {'revision': draft['revision']}, token)
            user['published'] = True
            persist(data)
        print(f'Подготовлен ведущий {i}/4.')
    print('Учётные записи и викторины подготовлены. Теперь выполните prepare.py rooms.')

def rooms():
    data = json.loads(FIXTURE.read_text(encoding='utf-8'))
    for i, room in enumerate(data['rooms'], 1):
        if not room.get('published'):
            raise SystemExit('Сначала завершите prepare.py provision.')
        token = login(room)
        # Only the generated load-test accounts are used. Closing active test rooms permits repeated runs.
        for active in call('GET', '/api/sessions/active', token=token):
            call('POST', f"/api/sessions/{active['id']}/close", token=token)
        session = call('POST', f"/api/events/{room['eventId']}/sessions", token=token)
        room['sessionId'] = session['id']
        persist(data)
        print(f'Открыта тестовая комната {i}/4.')

if __name__ == '__main__':
    if len(sys.argv) != 2 or sys.argv[1] not in ('init', 'provision', 'rooms'):
        raise SystemExit('Использование: python3 prepare.py init|provision|rooms')
    {'init': init, 'provision': provision, 'rooms': rooms}[sys.argv[1]]()
