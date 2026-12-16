// Browser integration with isolated API fixtures. Real-backend E2E is a separate opt-in suite.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { createServer } = require('node:http');
const { readFile } = require('node:fs/promises');
const { join } = require('node:path');
let chromium;
try { ({ chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')); } catch { /* Optional test tool. */ }
const options = { timeout: 60000, skip: !chromium && 'Set PLAYWRIGHT_MODULE to run Chrome checks' };
async function setup(t, role = 'ADMIN', initial = 'admin.html', enrolled = true) {
  const allowed = ['index.html','admin.html','app.js','config.js','style.css','favicon.svg','shared/ui.js','shared/api.js','admin/admin.js','admin/resources.js','admin/admin.css'];
  const server = createServer(async (req,res) => {
    const rawPath = new URL(req.url, 'http://localhost').pathname.slice(1) || 'index.html';
    const path = ['admin', 'admin/'].includes(rawPath) ? 'admin.html' : rawPath;
    if (!allowed.includes(path)) { res.writeHead(404).end(); return; }
    try { res.setHeader('Content-Type', path.endsWith('.js') ? 'text/javascript' : path.endsWith('.css') ? 'text/css' : path.endsWith('.svg') ? 'image/svg+xml' : 'text/html'); res.end(await readFile(join(__dirname,path))); }
    catch { res.writeHead(500).end(); }
  });
  await new Promise((resolve) => server.listen(0,'127.0.0.1',resolve));
  t.after(() => new Promise((resolve) => { server.closeAllConnections(); server.close(resolve); }));
  const browser = await chromium.launch({ headless: true, ...(process.env.CHROME_PATH ? { executablePath:process.env.CHROME_PATH } : {}) });
  t.after(() => browser.close());
  const context = await browser.newContext({ viewport: { width:1280,height:900 } });
  if (role) await context.addInitScript((r) => { if (!sessionStorage.getItem('fixtureInitialized')) { sessionStorage.setItem('token','access-'+r); sessionStorage.setItem('fixtureInitialized','1'); } },role);
  const page = await context.newPage(); page.setDefaultTimeout(10000);
  const scriptErrors = [];
  page.on('pageerror',(error) => scriptErrors.push(error.message));
  await page.route('https://fonts.googleapis.com/**',r => r.fulfill({status:200,body:''}));
  await page.route('https://fonts.gstatic.com/**',r => r.fulfill({status:200,body:''}));
  await page.route('**/favicon.ico',r => r.fulfill({status:204}));
  const state = {
    requests:[], refreshes:0, expired:false, refreshFails:false, fail:null, totp:{enabled:enrolled,setupPending:false},
    locations:[{id:1,name:'Hà Nội',province:'Hà Nội',address:'Bến A'},{id:2,name:'Hải Phòng',province:'Hải Phòng',address:'Bến B'}],
    operators:[{id:1,name:'Nhà xe A',address:'Bến A',phone:'0901234567',email:'operator@example.com',status:'ACTIVE'}],
    routes:[{id:1,origin:{id:1,name:'Hà Nội'},destination:{id:2,name:'Hải Phòng'},estimatedDurationMinutes:120,status:'ACTIVE'}],
    vehicles:[{id:1,operator:{id:1,name:'Nhà xe A'},licensePlate:'29A12345',vehicleType:'BUS',seatCapacity:40,status:'ACTIVE'}],
    trips:[{id:1,routeId:1,vehicleId:1,origin:'Hà Nội',destination:'Hải Phòng',operatorName:'Nhà xe A',vehicle:{seatCapacity:40},price:100000,availableSeats:30,status:'SCHEDULED',departureTime:'2027-01-20T08:00:00',arrivalTime:'2027-01-20T10:00:00'}],
    bookings:Array.from({length:27},(_,i)=>({id:i+1,bookingCode:'BK-'+(i+1),tripId:1,passengerName:'Hành khách '+(i+1),passengerPhone:'0901234567',quantity:1,unitPrice:100000,totalAmount:100000,status:i===0?'REFUND_PENDING':'CONFIRMED',bookedAt:'2026-12-01T08:00:00',holdExpiresAt:null})),
  };
  await page.route('**/api/**',async (route) => {
    const request=route.request(),url=new URL(request.url()),path=url.pathname,method=request.method();
    const token=request.headers().authorization || ''; let r=token.includes('ADMIN')?'ADMIN':token.includes('USER')?'USER':null;
    state.requests.push({path,method,query:url.search,body:request.postData()?request.postDataJSON():null});
    let body=null,code=200;
    const headers={'Content-Type':'application/json',Date:new Date().toUTCString()};
    const send=async()=>route.fulfill({status:code,headers,body:code===204?'':JSON.stringify(body)});
    const error=(status,message,error)=>{code=status;body={message,error};};
    const paged=(items)=>{const p=Number(url.searchParams.get('page')||0),size=Number(url.searchParams.get('size')||20); Object.assign(headers,{'X-Page':String(p),'X-Page-Size':String(size),'X-Total-Count':String(items.length),'X-Total-Pages':String(Math.ceil(items.length/size))});return items.slice(p*size,(p+1)*size);};
    if (state.fail && path===state.fail.path) { error(state.fail.status,state.fail.message,state.fail.code); state.fail=null;return send(); }
    if (path==='/api/auth/csrf') { body={token:'csrf-fixture'};return send(); }
    // Refresh and logout run on the session cookie, so both must carry the CSRF token.
    if (['/api/auth/refresh','/api/auth/logout'].includes(path) && request.headers()['x-xsrf-token']!=='csrf-fixture') { error(403,'CSRF token required','FORBIDDEN');return send(); }
    if (path==='/api/auth/refresh') { state.refreshes++; if(state.refreshFails)error(401,'Session expired','UNAUTHORIZED'); else {state.expired=false;body={token:'access-ADMIN-rotated'};} return send(); }
    if (state.expired && r) { error(401,'Access expired','UNAUTHORIZED');return send(); }
    if (path==='/api/auth/login') { const data=request.postDataJSON(); r=data.email.startsWith('admin')?'ADMIN':'USER';body={token:'access-'+r};return send(); }
    if (path==='/api/auth/logout') { code=204; return send(); }
    if (path.startsWith('/api/admin/') && (r!=='ADMIN' || !state.totp.enabled)) {error(r?403:401,'Forbidden','FORBIDDEN');return send();}
    if (path.startsWith('/api/auth/2fa') && r!=='ADMIN') {error(r?403:401,'Forbidden','FORBIDDEN');return send();}
    if (path==='/api/auth/me'||path==='/api/users/me') { if(!r)error(401,'Unauthenticated','UNAUTHORIZED');else body={id:1,role:r,fullName:r==='ADMIN'?'Quản trị kiểm thử':'Người dùng kiểm thử',email:r.toLowerCase()+'@example.com',phone:'0901234567',twoFactorEnabled:r==='ADMIN' && state.totp.enabled,...(method==='PUT'?request.postDataJSON():{})}; }
    else if (path==='/api/users/me/password') code=204;
    else if (path==='/api/auth/2fa') body=state.totp;
    else if (path==='/api/auth/2fa/setup') {
      const proof = request.postDataJSON();
      if (proof?.currentPassword !== 'TestPassword2026!') error(401,'Authentication is required','UNAUTHORIZED');
      else if (!state.totp.enabled && proof.setupCode !== 'a1b2c3d4e5f6a1b2c3d4e5f6') error(400,'Invalid verification code','INVALID_VERIFICATION_CODE');
      else if (state.totp.enabled && proof.code !== '654321') error(400,'Invalid verification code','INVALID_VERIFICATION_CODE');
      else {
        state.totp.setupPending = true;
        body = {secret:'ISOLATEDFIXTURE',otpauthUri:'otpauth://totp/fixture?secret=ISOLATEDFIXTURE'};
      }
    }
    else if (path==='/api/auth/2fa/enable') { state.totp={enabled:true,setupPending:false};code=204; }
    else if(path==='/api/locations') body=state.locations;
    else if(path==='/api/trips') body=paged(state.trips);
    else if(path==='/api/users/me/bookings') body=paged([]);
    else if(/^\/api\/trips\/\d+$/.test(path)) body=state.trips.find(x=>x.id===Number(path.split('/').at(-1)));
    else if(/^\/api\/bookings\/\d+$/.test(path)) { body=state.bookings.find(x=>x.id===Number(path.split('/').at(-1)));if(method==='DELETE')body.status='CANCELLED'; }
    else if(/^\/api\/admin\/bookings\/\d+\/refund$/.test(path)) { body=state.bookings.find(x=>x.id===Number(path.split('/').at(-2)));body.status='REFUNDED'; }
    else if(path==='/api/admin/dashboard/summary') {
      body = {
        catalogue: { locations: 2, operators: 1, routes: 1, vehicles: 1 },
        trips: { SCHEDULED: 21, IN_PROGRESS: 2, COMPLETED: 3, CANCELLED: 4 },
        bookings: { HELD: 0, CONFIRMED: 26, CANCELLED: 0, EXPIRED: 0, REFUND_PENDING: 1, REFUNDED: 0 }
      };
    }
    else if(path==='/api/admin/audit-logs') {
      const params=url.searchParams;
      const events=Array.from({length:22},(_,i)=>({
        eventId:'event-'+i,occurredAt:new Date(Date.parse('2026-12-12T17:21:00Z')-i*60000).toISOString(),
        action:'auth.login',outcome:i===0?'DENIED':'SUCCEEDED',actorId:7,subjectType:'user',subjectId:'7',
        requestId:'request-'+i,reason:'<b>fixture</b>',changeRef:null,
      }));
      body=paged(events.filter(e=>
        (!params.has('from')||Date.parse(e.occurredAt)>=Date.parse(params.get('from'))) &&
        (!params.has('to')||Date.parse(e.occurredAt)<Date.parse(params.get('to'))) &&
        ['action','outcome','actorId','subjectType','subjectId','requestId'].every(k=>!params.has(k)||String(e[k])===params.get(k))));
    }
    else if(path.startsWith('/api/admin/')) {
      const [, , ,resource,id]=path.split('/');const items=state[resource];
      if(!items)throw new Error('Unhandled fixture '+path);
      if(method==='GET') {
        body=items.filter(x=>(!url.searchParams.get('status')||x.status===url.searchParams.get('status'))&&(!url.searchParams.get('tripId')||x.tripId===Number(url.searchParams.get('tripId')))&&(!url.searchParams.get('q')||JSON.stringify(x).includes(url.searchParams.get('q'))));
        if(resource==='bookings'||resource==='trips')body=paged(body);
      } else if(method==='DELETE'){body=items.find(x=>x.id===Number(id));body.status='CANCELLED';}
      else {
        body={...request.postDataJSON(),id:id?Number(id):Math.max(...items.map(x=>x.id),0)+1};
        if(resource==='routes'){body.origin=state.locations.find(x=>x.id===body.originId);body.destination=state.locations.find(x=>x.id===body.destinationId);}
        if(resource==='vehicles')body.operator=state.operators.find(x=>x.id===body.operatorId);
        if(resource==='trips'){const r=state.routes.find(x=>x.id===body.routeId),v=state.vehicles.find(x=>x.id===body.vehicleId); Object.assign(body,{origin:r.origin.name,destination:r.destination.name,operatorName:v.operator.name,vehicle:{seatCapacity:v.seatCapacity},availableSeats:v.seatCapacity});}
        if(method==='POST'){body.status=resource==='trips'?'SCHEDULED':'ACTIVE';items.push(body);code=201;}
        else {const index=items.findIndex(x=>x.id===body.id);items[index]={...items[index],...body};body=items[index];}
      }
    } else throw new Error('Unhandled fixture '+method+' '+path);
    return send();
  });
  const origin='http://127.0.0.1:'+server.address().port;
  await page.goto(origin+'/'+initial);
  if(role==='ADMIN'&&initial.startsWith('admin'))await page.locator('#admin-shell').waitFor({state:'visible'});
  t.after(()=>assert.deepEqual(scriptErrors,[],'No JavaScript runtime errors'));
  return {page,state,origin};
}
async function navigate(page,name){await page.locator('[data-admin-view="'+name+'"]').click();await page.waitForFunction(()=>!document.querySelector('#admin-status').textContent.includes('Đang tải'));}
async function create(page,name,values){await navigate(page,name);await page.locator('#admin-create').click();const form=page.locator('#admin-edit-form');for(const [field,value]of Object.entries(values)){const input=form.locator('[name="'+field+'"]');if(await input.evaluate(el=>el.tagName==='SELECT'))await input.selectOption(String(value));else await input.fill(String(value));}await form.getByRole('button',{name:'Lưu',exact:true}).click();await page.locator('#admin-edit-dialog').waitFor({state:'hidden'});}

test('admin browser: role-based login, direct URL protection and reload',options,async t=>{
  const {page,state,origin}=await setup(t,null,'?login=1');
  await page.locator('#login-email').fill('admin@example.com');await page.locator('#login-form [name="password"]').fill('AdminFixture2026!');await page.locator('#login-form button.primary').click();
  await page.waitForURL('**/admin.html');await page.locator('#overview-cards .admin-card').first().waitFor();
  assert.equal(await page.locator('#admin-who').textContent(),'Quản trị kiểm thử');
  await page.reload();await page.locator('#overview-cards .admin-card').first().waitFor();
  await page.locator('#admin-logout').click();await page.waitForURL('**/?login=1');
  assert.equal(await page.evaluate(()=>sessionStorage.getItem('token')),null);
  await page.locator('#login-email').fill('user@example.com');await page.locator('#login-form [name="password"]').fill('UserFixture2026!');await page.locator('#login-form button.primary').click();
  await page.locator('#view-search').waitFor({state:'visible'});assert.ok(!page.url().includes('admin.html'));
  const count=state.requests.filter(r=>r.path.startsWith('/api/admin/')).length;
  await page.goto(origin+'/admin.html#trips');await page.waitForURL(origin+'/');
  assert.equal(state.requests.filter(r=>r.path.startsWith('/api/admin/')).length,count);
});
test('admin browser: anonymous direct URL returns to shared login',options,async t=>{const{page}=await setup(t,null);await page.waitForURL('**/?login=1');await page.locator('#login-form').waitFor({state:'visible'});});
test('admin browser: catalogue and trip create/edit use actual DTO shapes',options,async t=>{
  const {page,state}=await setup(t);
  await create(page,'locations',{name:'Địa điểm E2E',province:'Test',address:'Địa chỉ E2E'});
  const row=page.locator('#admin-table tbody tr').filter({hasText:'Địa điểm E2E'});await row.getByRole('button',{name:'Chỉnh sửa'}).click();await page.locator('#admin-edit-form [name="address"]').fill('Địa chỉ cập nhật');await page.locator('#admin-edit-form button.primary').click();await row.filter({hasText:'Địa chỉ cập nhật'}).waitFor();
  await create(page,'operators',{name:'Nhà xe E2E',address:'Địa chỉ',phone:'0901234567',email:'new@example.com'});
  await create(page,'routes',{originId:2,destinationId:3,estimatedDurationMinutes:90});
  await create(page,'vehicles',{operatorId:2,licensePlate:'30A99999',vehicleType:'LIMOUSINE',seatCapacity:16});
  await create(page,'trips',{routeId:2,vehicleId:2,departureTime:'2027-02-20T08:00',arrivalTime:'2027-02-20T10:00',price:250000});
  const posted=state.requests.filter(r=>r.path==='/api/admin/trips'&&r.method==='POST').at(-1).body;
  assert.deepEqual(posted,{routeId:2,vehicleId:2,departureTime:'2027-02-20T08:00',arrivalTime:'2027-02-20T10:00',price:250000});
  assert.equal(state.vehicles.at(-1).seatCapacity,16);
});
test('admin browser: validation and API constraint errors preserve form data',options,async t=>{
  const {page,state}=await setup(t);await navigate(page,'routes');await page.locator('#admin-create').click();
  await page.locator('#admin-edit-form [name="originId"]').selectOption('1');await page.locator('#admin-edit-form [name="destinationId"]').selectOption('1');await page.locator('#admin-edit-form [name="estimatedDurationMinutes"]').fill('120');await page.locator('#admin-edit-form button.primary').click();await page.locator('#admin-edit-form .form-error').waitFor({state:'visible'});
  assert.match(await page.locator('#admin-edit-form .form-error').textContent(),/phải khác/);
  assert.equal(state.requests.filter(r=>r.path==='/api/admin/routes'&&r.method==='POST').length,0);
  await page.locator('#admin-edit-dialog [data-close-dialog]').first().click();await navigate(page,'locations');await page.locator('#admin-create').click();
  for(const [name,value]of Object.entries({name:'Trùng',province:'Test',address:'Address'}))await page.locator('#admin-edit-form [name="'+name+'"]').fill(value);
  state.fail={path:'/api/admin/locations',status:409,message:'Location already exists',code:'DUPLICATE_LOCATION'};
  await page.locator('#admin-edit-form button.primary').click();await page.locator('#admin-edit-form .form-error').waitFor({state:'visible'});assert.match(await page.locator('#admin-edit-form .form-error').textContent(),/DUPLICATE_LOCATION/);assert.equal(await page.locator('#admin-edit-form [name="name"]').inputValue(),'Trùng');
});
test('admin browser: booking pagination, details, cancellation and manual refund confirmation',options,async t=>{
  const {page,state}=await setup(t);await navigate(page,'bookings');
  await page.locator('#admin-pager [data-page="1"]').first().click();await page.waitForFunction(()=>document.querySelector('#data-count').textContent.includes('Trang 2/2'));assert.equal(await page.locator('#admin-table tbody tr').count(),7);
  await page.locator('#admin-filters [name="status"]').selectOption('REFUND_PENDING');await page.locator('#admin-filters button.primary').click();await page.locator('#admin-table tbody tr').getByRole('button',{name:'Chi tiết'}).click();await page.locator('#admin-detail-dialog').waitFor({state:'visible'});assert.match(await page.locator('#admin-detail').textContent(),/Hà Nội → Hải Phòng/);await page.locator('#admin-detail-dialog [data-close-dialog]').click();
  await page.getByRole('button',{name:'Ghi nhận hoàn tiền',exact:true}).click();await page.locator('#admin-confirm-dialog').waitFor({state:'visible'});assert.match(await page.locator('#admin-confirm-message').textContent(),/không chuyển tiền/);await page.locator('#admin-confirm-dialog [data-close-dialog]').first().click();assert.equal(state.bookings[0].status,'REFUND_PENDING');
  await page.getByRole('button',{name:'Ghi nhận hoàn tiền',exact:true}).click();await page.locator('#admin-confirm-form button.primary').click();await page.locator('#admin-empty').waitFor({state:'visible'});assert.equal(state.bookings[0].status,'REFUNDED');
  await page.locator('#admin-filters [name="status"]').selectOption('CONFIRMED');await page.locator('#admin-filters button.primary').click();await page.getByRole('button',{name:'Hủy vé',exact:true}).first().click();await page.locator('#admin-confirm-form button.primary').click();await page.locator('#admin-confirm-dialog').waitFor({state:'hidden'});assert.equal(state.bookings[1].status,'CANCELLED');
  await navigate(page,'trips');await page.getByRole('button',{name:'Hủy chuyến'}).click();await page.locator('#admin-confirm-form button.primary').click();await page.locator('#admin-confirm-dialog').waitFor({state:'hidden'});assert.equal(state.trips[0].status,'CANCELLED');
});
test('admin browser: read-only audit log uses Vietnam time, filters, paging and event details',options,async t=>{
  const {page,state}=await setup(t,'ADMIN','admin.html#audit-logs');
  const auditRequests=()=>state.requests.filter(r=>r.path==='/api/admin/audit-logs');
  const form=page.locator('#admin-filters');
  const field=name=>form.locator('[name="'+name+'"]');
  const rows=page.locator('#admin-table tbody tr');
  await rows.first().waitFor();
  assert.equal(await rows.count(),20);
  assert.equal(await page.locator('#admin-create').isVisible(),false);
  assert.equal(await page.locator('[data-action="edit"]').count(),0);
  assert.match(await rows.first().textContent(),/00:21:00/);
  assert.match(await rows.first().textContent(),/Bị từ chối/);
  await rows.nth(1).locator('button').click();
  assert.match(await page.locator('#admin-detail').textContent(),/request-1/);
  assert.match(await page.locator('#admin-detail').textContent(),/<b>fixture<\/b>/);
  assert.equal(await page.locator('#admin-detail b').count(),0);
  await page.keyboard.press('Escape');
  await field('from').fill('2026-12-13T00:00');
  await field('to').fill('2026-12-13T00:00');
  await form.locator('.primary').click();
  assert.equal(await field('to').evaluate(el=>el.validity.customError),true);
  assert.equal(auditRequests().length,1);
  await field('to').fill('2026-12-13T00:21');
  await field('outcome').selectOption('SUCCEEDED');
  await field('action').fill('auth.login');
  await form.locator('.primary').click();
  await page.getByText('21 sự kiện · Trang 1/2').waitFor();
  await page.locator('#admin-pager [data-page="1"]').first().click();
  await page.getByText('21 sự kiện · Trang 2/2').waitFor();
  assert.equal(await rows.count(),1);
  assert.match(await rows.first().textContent(),/00:00:00/);
  const params=new URLSearchParams(auditRequests().at(-1).query);
  assert.equal(params.get('from'),'2026-12-12T17:00:00.000Z');
  assert.equal(params.get('to'),'2026-12-12T17:21:00.000Z');
  assert.equal(params.get('action'),'auth.login');
  assert.equal(params.get('outcome'),'SUCCEEDED');
  await form.locator('summary').click();
  await field('requestId').fill('missing');
  await form.locator('.primary').click();
  await page.locator('#admin-empty').waitFor();
  assert.equal(new URLSearchParams(auditRequests().at(-1).query).get('page'),'0');
  await page.locator('#admin-filter-reset').click();
  await page.getByText('22 sự kiện · Trang 1/2').waitFor();
  assert.equal(await field('from').inputValue(),'');
  await page.setViewportSize({width:390,height:850});
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
  state.fail={path:'/api/admin/audit-logs',status:503,message:'Thử lại sau',code:'SERVICE_UNAVAILABLE'};
  await page.locator('#audit-refresh').click();
  await page.locator('#admin-status.error').waitFor();
  assert.equal(await rows.count(),0);
  await page.locator('#audit-refresh').click();
  await rows.first().waitFor();
  assert.ok(auditRequests().every(r=>r.method==='GET'));
  assert.equal(state.requests.some(r=>r.path.startsWith('/api/admin/')&&r.path!=='/api/admin/audit-logs'),false);
});
test('admin browser: account, password editing and responsive navigation',options,async t=>{
  const {page,state}=await setup(t);await navigate(page,'account');
  // The account data arrives after navigation; filling earlier would be overwritten by it.
  await page.waitForFunction(()=>document.querySelector('#admin-profile-form [name="email"]').value!=='');
  await page.locator('#admin-profile-form [name="fullName"]').fill('Quản trị cập nhật');await page.locator('#admin-profile-form button.primary').click();await page.waitForFunction(()=>document.querySelector('#admin-who').textContent==='Quản trị cập nhật');
  const password=page.locator('#admin-password-form [name="newPassword"]');await password.fill('short');assert.equal(await page.locator('#admin-password-form button.primary').isDisabled(),true);await password.fill('AdminStrong2026!');assert.equal(await page.locator('#admin-password-form button.primary').isDisabled(),false);
  await password.press(process.platform==='darwin'?'Meta+A':'Control+A');await password.press('Backspace');assert.equal(await password.inputValue(),'');
  for(const width of [320,390,768,1280]){await page.setViewportSize({width,height:850});assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false,'No document overflow at '+width);}
  await page.setViewportSize({width:390,height:850});await page.locator('#admin-menu').click();await page.locator('[data-admin-view="vehicles"]').click();await page.locator('#admin-table tbody tr').first().waitFor();assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
});
test('admin browser: enrollment gates all console resources and requires a fresh login',options,async t=>{
  const { page, state } = await setup(t, 'ADMIN', 'admin.html#vehicles', false);
  await page.locator('#admin-account').waitFor({state:'visible'});
  assert.equal(await page.locator('[data-admin-view="vehicles"]').isVisible(), false);
  assert.equal(await page.locator('[data-admin-view="audit-logs"]').isVisible(), false);
  assert.equal(state.requests.some(r => r.path.startsWith('/api/admin/')), false);
  const password = page.locator('#totp-setup-form [name="currentPassword"]');
  await page.locator('#totp-setup-code').fill('a1b2c3d4e5f6a1b2c3d4e5f6');
  await password.fill('incorrect');
  await page.locator('#totp-setup').click();
  await page.locator('#totp-setup-form .form-error').waitFor({state:'visible'});
  assert.equal(state.refreshes, 0);
  await password.fill('TestPassword2026!');
  await page.locator('#totp-setup').click();
  await page.locator('#totp-secret').waitFor({state:'visible'});
  await page.locator('#totp-enable-form [name="code"]').fill('123456');
  await page.locator('#totp-enable-form button.primary').click();
  await page.waitForURL('**/?login=1&totp=enabled');
  assert.equal(state.totp.enabled, true);
  assert.equal(await page.evaluate(() => sessionStorage.getItem('token')), null);
});

test('admin browser: switching an active authenticator asks for the current code',options,async t=>{
  const { page, state } = await setup(t, 'ADMIN', 'admin.html#account');
  await page.locator('#totp-current').waitFor({state:'visible'});
  assert.equal(await page.locator('#totp-setup-code-field').isVisible(), false);
  await page.locator('#totp-setup-form [name="currentPassword"]').fill('TestPassword2026!');
  await page.locator('#totp-current-code').fill('654321');
  await page.locator('#totp-setup').click();
  await page.locator('#totp-secret').waitFor({state:'visible'});
  assert.equal(state.totp.enabled, true);
  assert.equal(state.totp.setupPending, true);
});

test('admin browser: refresh after reload and session expiration share the user client',options,async t=>{
  const {page,state}=await setup(t);state.expired=true;await page.reload();await page.locator('#overview-cards .admin-card').first().waitFor();assert.equal(state.refreshes,1);assert.equal(await page.evaluate(()=>sessionStorage.getItem('token')),'access-ADMIN-rotated');
  state.expired=true;state.refreshFails=true;await page.reload();await page.waitForURL('**/?login=1');assert.equal(await page.evaluate(()=>sessionStorage.getItem('token')),null);
});
test('admin browser: dashboard failure displays an error without invented totals',options,async t=>{
  const {page,state}=await setup(t);await page.locator('#overview-cards .admin-card').first().waitFor();state.fail={path:'/api/admin/dashboard/summary',status:503,message:'Database unavailable',code:'SERVICE_UNAVAILABLE'};await page.locator('#overview-refresh').click();await page.locator('#admin-status[role="alert"]').waitFor();assert.equal(await page.locator('#overview-cards .admin-card').count(),0);
});

test('admin browser: rewritten trailing-slash Admin URL loads root assets',options,async t=>{
  const {page}=await setup(t,'ADMIN','admin/');
  await page.locator('#overview-cards .admin-card').first().waitFor();
  assert.ok(page.url().endsWith('/admin/'));
});

test('Dashboard reads one aggregate and trip pagination retains the active filter', options, async (t) => {
  const {page, state} = await setup(t);
  await page.locator('#overview-cards .admin-card').first().waitFor();
  assert.deepEqual(state.requests.filter(r => r.path.startsWith('/api/admin/')).map(r => r.path),
    ['/api/admin/dashboard/summary']);
  assert.deepEqual(await page.locator('#overview-cards strong').allTextContents(), ['2','1','1','1','30','1']);
  assert.equal(await page.locator('#overview-bookings strong').first().textContent(), '0');
  for (let id = 2; id <= 22; id++) state.trips.push({...state.trips[0], id, status: id === 22 ? 'CANCELLED' : 'SCHEDULED'});
  await navigate(page, 'trips');
  await page.locator('#admin-filters [name="status"]').selectOption('SCHEDULED');
  await page.locator('#admin-filters button.primary').click();
  await page.getByText('21 chuyến xe · Trang 1/2').waitFor();
  assert.equal(await page.locator('#admin-table tbody tr').count(), 20);
  await page.locator('#admin-pager [data-page="1"]').last().click();
  await page.getByText('21 chuyến xe · Trang 2/2').waitFor();
  assert.equal(await page.locator('#admin-table tbody tr').count(), 1);
  const query = new URLSearchParams(state.requests.filter(r => r.path === '/api/admin/trips').at(-1).query);
  assert.deepEqual([query.get('status'), query.get('page'), query.get('size')], ['SCHEDULED','1','20']);
});
