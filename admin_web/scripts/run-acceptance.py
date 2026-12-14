"""Real browser -> built Vite preview proxy -> Spring Boot JAR -> disposable MySQL.

Never loads backend .env or the developer's demo credentials. Only this script's
uniquely named, labelled container can be removed in cleanup.
"""
import base64
import datetime
import json
import os
import pathlib
import re
import secrets
import shutil
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
import zipfile

web = pathlib.Path(__file__).resolve().parents[1]
root = web.parent
backend = root / 'backend_app'
jar = backend / 'target/identity-service-0.0.1-SNAPSHOT.jar'
run_id = datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%dT%H%M%SZ') + '-' + uuid.uuid4().hex[:6]
artifacts = backend / 'target/admin-web-acceptance' / run_id
artifacts.mkdir(parents=True, exist_ok=False)
container = 'dacn2-admin-web-' + uuid.uuid4().hex[:12]
root_password = secrets.token_urlsafe(24)
admin_password = secrets.token_urlsafe(20)
member_password = secrets.token_urlsafe(20)
jwt = base64.b64encode(secrets.token_bytes(32)).decode()
hidden = (root_password, admin_password, member_password, jwt)
children = []
open_logs = []
container_created = False
exit_code = 1
summary = {'run_id': run_id, 'scope': 'isolated local browser acceptance A05/A06',
           'developer_env_loaded': False, 'developer_database_used': False,
           'fixture': 'MySQL8.0.36 + actual Spring Boot JAR + built Vite preview + Chrome',
           'fault_injection': ['one dashboard500', 'one TOKEN_EXPIRED401 with real refresh', 'one aborted write'],
           'trace_video_storage_state': 'disabled', 'passed': False}

def redacted(value):
    for secret in hidden:
        value = value.replace(secret, '[redacted]')
    return value

def command(args, label, env=None, timeout=120):
    result = subprocess.run(args, cwd=web, env=env, capture_output=True, timeout=timeout)
    output = redacted((result.stdout + result.stderr).decode('utf-8', errors='replace'))
    (artifacts / (label + '.log')).write_text(output, encoding='utf-8')
    if result.returncode:
        raise RuntimeError(label + ' failed; see its redacted log.')
    return output.strip()

def launch(args, label, env):
    path = artifacts / (label + '.log')
    log = path.open('w', encoding='utf-8')
    open_logs.append(log)
    child = subprocess.Popen(args, cwd=web, env=env, stdout=log, stderr=subprocess.STDOUT)
    children.append(child)
    return child, path

def json_call(origin, path, data=None):
    payload = None if data is None else json.dumps(data).encode('utf-8')
    req = urllib.request.Request(origin + path, data=payload, headers={'Content-Type': 'application/json'})
    with urllib.request.urlopen(req, timeout=15) as response:
        return json.loads(response.read())

def free_port():
    with socket.socket() as listener:
        listener.bind(('127.0.0.1', 0))
        return listener.getsockname()[1]

try:
    if not jar.exists():
        raise RuntimeError('Build backend first: cd backend_app; .\\mvnw.cmd -B verify')
    with zipfile.ZipFile(jar) as archive:
        if archive.read('META-INF/resources/admin-openapi.json') != (root / 'contracts/admin/admin-openapi.json').read_bytes():
            raise RuntimeError('Backend JAR is stale. Build backend again before acceptance.')
    command(['node', 'node_modules/typescript/bin/tsc', '--noEmit'], 'typecheck')
    command(['node', 'node_modules/vite/bin/vite.js', 'build'], 'build')
    command(['docker', 'info', '--format', '{{.ServerVersion}}'], 'docker-version')
    fixture_env = dict(os.environ)
    fixture_env['MYSQL_ROOT_PASSWORD'] = root_password
    fixture_env['MYSQL_PWD'] = root_password
    print('Starting disposable MySQL fixture...', flush=True)
    command(['docker', 'run', '--detach', '--rm', '--name', container,
             '--label', 'dacn2.scope=admin-web-acceptance', '--env', 'MYSQL_ROOT_PASSWORD',
             '--env', 'MYSQL_DATABASE=admin_web_acceptance', '--publish', '127.0.0.1::3306', 'mysql:8.0.36'],
            'mysql-start', fixture_env)
    container_created = True
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        result = subprocess.run(['docker', 'exec', '--env', 'MYSQL_PWD', container, 'mysql', '-h127.0.0.1', '-uroot', '-N', '-e', 'SELECT 1'],
                                env=fixture_env, capture_output=True, timeout=10)
        if result.returncode == 0:
            break
        time.sleep(1)
    else:
        raise RuntimeError('MySQL fixture did not become ready.')
    mysql_port = command(['docker', 'port', container, '3306/tcp'], 'mysql-port').split(':')[-1]
    java = pathlib.Path(os.environ.get('JAVA_HOME', r'C:\Program Files\Java\jdk-21')) / 'bin' / ('java.exe' if os.name == 'nt' else 'java')
    app_env = dict(os.environ)
    app_env.update(DB_URL=f'jdbc:mysql://127.0.0.1:{mysql_port}/admin_web_acceptance?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&allowPublicKeyRetrieval=true&useSSL=false',
                   DB_USERNAME='root', DB_PASSWORD=root_password, JWT_SECRET_BASE64=jwt, BCRYPT_COST='4', VOICE_PROVIDER='stub',
                   ADMIN_BOOTSTRAP_MODE='demo', ADMIN_BOOTSTRAP_CONFIRM='LOCAL_ONLY',
                   ADMIN_BOOTSTRAP_EMAIL='admin.demo@dacn2.local', ADMIN_BOOTSTRAP_PASSWORD=admin_password)
    print('Provisioning isolated admin and starting actual backend...', flush=True)
    command([str(java), '-Dloader.main=com.rinminh.backend_app.admin.tool.AdminBootstrapTool', '-cp', str(jar),
             'org.springframework.boot.loader.launch.PropertiesLauncher'], 'bootstrap', app_env)
    for key in list(app_env):
        if key.startswith('ADMIN_BOOTSTRAP_'):
            app_env.pop(key)
    app, app_log = launch([str(java), '-jar', str(jar), '--server.port=0', '--server.address=127.0.0.1',
         '--app.voice.provider=stub', '--app.auth.register-requests-per-minute=100'], 'backend', app_env)
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        found = re.search(r'Tomcat started on port (\d+)', app_log.read_text(encoding='utf-8', errors='replace'))
        if found:
            origin = 'http://127.0.0.1:' + found.group(1)
            break
        if app.poll() is not None:
            raise RuntimeError('Isolated backend exited before startup.')
        time.sleep(.3)
    else:
        raise RuntimeError('Isolated backend startup timed out.')
    assert json_call(origin, '/actuator/health') == {'status': 'UP'}
    member_email = 'browser-member@example.test'
    member = json_call(origin, '/api/v1/auth/register', {'displayName': 'Người dùng kiểm thử', 'email': member_email, 'password': member_password})
    for n in range(1, 24):
        json_call(origin, '/api/v1/auth/register', {'displayName': f'Người dùng {n:02}', 'email': f'fixture-{n:02}@example.test', 'password': member_password})
    json_call(origin, '/api/v1/auth/register', {'displayName': 'Literal 50%_!', 'email': 'literal@example.test', 'password': member_password})
    preview_port = free_port()
    front_env = dict(os.environ); front_env['ADMIN_API_TARGET'] = origin
    preview, _ = launch(['node', 'node_modules/vite/bin/vite.js', 'preview', '--host', '127.0.0.1', '--port', str(preview_port), '--strictPort'], 'preview', front_env)
    web_origin = f'http://127.0.0.1:{preview_port}'
    deadline = time.monotonic() + 25
    while time.monotonic() < deadline:
        try:
            with urllib.request.urlopen(web_origin, timeout=2) as response:
                if response.status == 200: break
        except (urllib.error.URLError, TimeoutError):
            pass
        if preview.poll() is not None:
            raise RuntimeError('Vite preview exited.')
        time.sleep(.3)
    else:
        raise RuntimeError('Vite preview did not start.')
    test_env = dict(os.environ)
    test_env.update(ADMIN_WEB_URL=web_origin, ADMIN_E2E_BACKEND=origin, ADMIN_E2E_ISOLATED='1',
                    ADMIN_E2E_EMAIL='admin.demo@dacn2.local', ADMIN_E2E_PASSWORD=admin_password,
                    ADMIN_E2E_MEMBER_EMAIL=member_email, ADMIN_E2E_MEMBER_PASSWORD=member_password, ADMIN_E2E_MEMBER_ID=member['id'])
    print('Running real Chrome browser acceptance (isolated data only)...', flush=True)
    result = subprocess.run(['node', 'node_modules/@playwright/test/cli.js', 'test'], cwd=web, env=test_env, capture_output=True, timeout=420)
    (artifacts / 'playwright.log').write_text(redacted((result.stdout + result.stderr).decode('utf-8', errors='replace')), encoding='utf-8')
    report = web / 'test-results/results.json'
    if report.exists():
        raw = json.loads(report.read_text(encoding='utf-8'))
        summary['browser_stats'] = raw.get('stats', {})
        (artifacts / 'results.json').write_text(redacted(report.read_text(encoding='utf-8')), encoding='utf-8')
    images = web / 'test-results/screenshots'
    if images.exists():
        shutil.copytree(images, artifacts / 'screenshots')
    if result.returncode:
        raise RuntimeError('Browser acceptance failed; inspect redacted playwright.log/results.json.')
    summary['passed'] = True
    exit_code = 0
except Exception as error:
    summary['error'] = redacted(str(error))
    print(summary['error'], flush=True)
finally:
    for child in reversed(children):
        if child.poll() is None:
            child.terminate()
            try: child.wait(timeout=8)
            except subprocess.TimeoutExpired: child.kill(); child.wait(timeout=5)
    for log in open_logs:
        log.close()
    for path in artifacts.glob('*.log'):
        path.write_text(redacted(path.read_text(encoding='utf-8', errors='replace')), encoding='utf-8')
    if container_created:
        # Verify ownership before deleting exactly the fixture container/anonymous volume.
        inspected = subprocess.run(['docker', 'inspect', '--format', '{{index .Config.Labels "dacn2.scope"}}', container], capture_output=True, timeout=15)
        if inspected.returncode == 0 and inspected.stdout.decode().strip() == 'admin-web-acceptance' and re.fullmatch(r'dacn2-admin-web-[0-9a-f]{12}', container):
            removed = subprocess.run(['docker', 'rm', '--force', '--volumes', container], capture_output=True, timeout=30)
            summary['fixture_removed'] = removed.returncode == 0
        else:
            summary['fixture_removed'] = False
    (artifacts / 'summary.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    print(json.dumps({'passed': summary['passed'], 'browser_stats': summary.get('browser_stats'), 'evidence': str(artifacts.relative_to(root)), 'fixture_removed': summary.get('fixture_removed')}, ensure_ascii=True), flush=True)
sys.exit(exit_code)
