"""Makes test accounts on the local development server for the UI tests (ios/README.md "The UI tests").

    python3 -I ios/tools/dev_accounts.py onboarded:alice,onboarded:bob,new:carol > accounts.json

Needs `make serve` (the container `smoke-detector-api` and the mail catcher). Every account goes the real way: it is
registered, its mail is sent to the mail catcher, its address is confirmed with the token of the mail, and for
`onboarded` the plan is saved. Nothing is written into the database by hand. The server allows five registrations an
hour from one client address, so each account is registered from a loopback address of its own inside the container.
Development only: everything is at localhost, and the addresses are at example.org.

The output: {"<name>": {"email": …, "password": …, "displayName": …, "userId": …}}.
"""
import base64
import json
import random
import re
import subprocess
import sys
import time
import urllib.request
import uuid

CONTAINER = 'smoke-detector-api'
INSIDE = 'http://127.0.0.1:8080/api/v1'
API = 'http://localhost:8080/api/v1'
MAILS = 'http://localhost:8025/api/v1'
# New for every run; the tests read it from the output.
PASSWORD = uuid.uuid4().hex
CONSENT = {'accepted': True, 'version': 'draft-2'}
PLAN = {'startingBaseline': 12, 'goalMode': 'reduce', 'target': 6, 'taperSpeed': 'normal', 'defaultProduct': 'cigarette'}


def ask(method, url, body=None, token=None):
    request = urllib.request.Request(url, method=method, data=None if body is None else json.dumps(body).encode())
    request.add_header('Content-Type', 'application/json')
    if token:
        request.add_header('Authorization', f'Bearer {token}')
    with urllib.request.urlopen(request, timeout=30) as answer:
        text = answer.read()
        return json.loads(text) if text else None


def register(account, locale):
    address = '127.{}.{}.{}'.format(*(random.randint(1, 254) for _ in range(3)))
    body = {
        'email': account['email'], 'password': account['password'], 'displayName': account['displayName'],
        'avatar': 'avatar-01', 'locale': locale, 'timeZone': 'Europe/Vienna',
        'consents': {'age18': CONSENT, 'art9': CONSENT, 'privacy': CONSENT},
    }
    answer = subprocess.run(
        ['docker', 'exec', '-i', CONTAINER, 'curl', '-sS', '-w', '\n%{http_code}', '--interface', address,
         '-H', 'Content-Type: application/json', '--data-binary', '@-', f'{INSIDE}/auth/register'],
        input=json.dumps(body), capture_output=True, text=True, check=True).stdout
    if not answer.endswith('\n202'):
        sys.exit(f'registering failed: {answer}')


def mail_token(email):
    for _ in range(30):
        for mail in ask('GET', f'{MAILS}/messages?limit=200')['messages']:
            if mail['To'][0]['Address'] == email:
                text = ask('GET', f'{MAILS}/message/{mail["ID"]}')['Text']
                return re.search(r'token=([A-Za-z0-9_.~-]+)', text).group(1)
        time.sleep(1)
    sys.exit('no mail arrived in the mail catcher')


def main():
    run = format(int(time.time()), 'x')
    accounts = {}
    wanted = [item.split(':') for item in sys.argv[1].split(',')]
    for kind, name in wanted:
        accounts[name] = {'email': f'ios-{name}.{run}@example.org', 'password': PASSWORD, 'displayName': name.capitalize()}
        register(accounts[name], 'de' if name.startswith('de') else 'en')
    subprocess.run(['docker', 'exec', CONTAINER, 'php', 'bin/console', 'mail:send'], check=True, capture_output=True)
    for kind, name in wanted:
        account = accounts[name]
        session = ask('POST', f'{API}/auth/verify-email', {
            'token': mail_token(account['email']), 'password': account['password'], 'refreshIn': 'body'})
        claims = session['accessToken'].split('.')[1]
        account['userId'] = json.loads(base64.urlsafe_b64decode(claims + '=' * (-len(claims) % 4)))['sub']
        if kind == 'onboarded':
            ask('PUT', f'{API}/me/plan', PLAN, session['accessToken'])
    json.dump(accounts, sys.stdout, indent=1)


if __name__ == '__main__':
    main()
