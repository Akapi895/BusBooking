// Writes test records. Explicitly opt in ONLY against an isolated, disposable local database.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { createHmac, randomUUID } = require('node:crypto');
let chromium;
try { ({chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright')); } catch { /* Optional test dependency. */ }
const enabled=process.env.BB_E2E_DISPOSABLE==='1'&&process.env.BB_E2E_URL&&process.env.BB_E2E_ADMIN_EMAIL&&process.env.BB_E2E_ADMIN_PASSWORD;
const config={timeout:180000,skip:!enabled||!chromium?'Requires explicit disposable-local environment and Playwright':false};
test('local backend E2E: ADMIN CRUD, USER holds/reload/cancel, trip cancellation and recorded refund',config,async t=>{
  const base=new URL(process.env.BB_E2E_URL);
  assert.ok(['127.0.0.1','localhost','[::1]'].includes(base.hostname),'Only local targets are accepted');
  const mail=new URL(process.env.BB_E2E_MAILPIT_URL||'http://127.0.0.1:18025');
  assert.ok(['127.0.0.1','localhost','[::1]'].includes(mail.hostname));
  const request=async(path,body,token,method=body?'POST':'GET')=>{
    const response=await fetch(new URL('/api'+path,base),{method,headers:{...(body?{'Content-Type':'application/json'}:{}),...(token?{Authorization:'Bearer '+token}:{})},body:body?JSON.stringify(body):undefined});
    return {status:response.status,body:response.status===204?null:await response.json(),headers:response.headers};
  };
  async function otp(email){
    for(let i=0;i<30;i++){
      const inbox=await fetch(new URL('/api/v1/messages',mail)).then(r=>r.json());
      for(const item of inbox.messages||[])if(item.To?.some(to=>to.Address===email)){
        const code=item.Snippet.match(/(?<![0-9])[0-9]{8}(?![0-9])/);
        if(code)return code[0];
      }
      await new Promise(r=>setTimeout(r,250));
    }
    throw new Error('OTP not delivered to the disposable Mailpit inbox');
  }
  const adminEmail=process.env.BB_E2E_ADMIN_EMAIL,adminPassword=process.env.BB_E2E_ADMIN_PASSWORD;
  let adminSecret = process.env.BB_E2E_ADMIN_TOTP_SECRET;
  let lastCounter = -1;

  async function authenticatorCode() {
    const wait = (lastCounter + 1) * 30000 + 300 - Date.now();
    if (wait > 0) await new Promise(resolve => setTimeout(resolve, wait));
    // Match the server's six-digit RFC 6238 codes from the disposable account's setup key.
    const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
    const bits = Array.from(adminSecret, ch => alphabet.indexOf(ch).toString(2).padStart(5, '0')).join('');
    const key = Buffer.from((bits.match(/.{8}/g) || []).map(byte => parseInt(byte, 2)));
    lastCounter = Math.floor(Date.now() / 30000);
    const input = Buffer.alloc(8);
    input.writeBigUInt64BE(BigInt(lastCounter));
    const hash = createHmac('sha1', key).update(input).digest();
    return String((hash.readUInt32BE(hash.at(-1) & 15) & 0x7fffffff) % 1000000).padStart(6, '0');
  }
  const browser=await chromium.launch({headless:true,...(process.env.CHROME_PATH?{executablePath:process.env.CHROME_PATH}:{})});t.after(()=>browser.close());
  const page=await browser.newPage({viewport:{width:1280,height:900}}),errors=[];
  page.on('pageerror',e=>errors.push(e.message));page.on('console',m=>{if (m.type() === 'error' && !(m.location().url.endsWith('/api/auth/login') &&
        m.text().includes('status of 403'))) errors.push(m.text());});page.on('dialog',d=>d.accept());
  await page.route('https://fonts.googleapis.com/**',r=>r.fulfill({status:200,body:''}));await page.route('https://fonts.gstatic.com/**',r=>r.fulfill({status:200,body:''}));
  async function login(email,password) {
    await page.goto(new URL('/?login=1',base).href);
    await page.locator('#login-email').fill(email);
    await page.locator('#login-form [name="password"]').fill(password);
    await page.locator('#login-form button.primary').click();
    if (email === adminEmail && adminSecret) {
      await page.locator('#totp-code').fill(await authenticatorCode());
      await page.locator('#totp-form button.primary').click();
    }
  }
  await page.goto(new URL('/admin',base).href);await page.waitForURL('**/?login=1');
  await login(adminEmail,adminPassword);
  await page.waitForURL('**/admin.html');
  if (!adminSecret) {
    await page.locator('#admin-account').waitFor({state:'visible'});
    await page.locator('#totp-setup-form [name="currentPassword"]').fill(adminPassword);
    await page.locator('#totp-setup-code').fill(process.env.E2E_ADMIN_SETUP_CODE||'DE0000000000000000000001');
    await page.locator('#totp-setup').click();
    await page.locator('#totp-secret').waitFor({state:'visible'});
    adminSecret = await page.locator('#totp-secret-value').inputValue();
    await page.locator('#totp-enable-form [name="code"]').fill(await authenticatorCode());
    await page.locator('#totp-enable-form button.primary').click();
    await page.waitForURL('**/?login=1&totp=enabled');
    await login(adminEmail,adminPassword);
    await page.waitForURL('**/admin.html');
  }
  await page.locator('#overview-cards .admin-card').first().waitFor();
  const adminToken=await page.evaluate(()=>sessionStorage.getItem('token'));
  const suffix=randomUUID().replaceAll('-','').slice(0,10).toUpperCase();
  async function create(resource,values){
    await page.locator('[data-admin-view="'+resource+'"]').click();await page.waitForFunction(()=>!document.querySelector('#admin-status').textContent.includes('Đang tải'));
    await page.locator('#admin-create').click();
    for(const [name,value]of Object.entries(values)){const input=page.locator('#admin-edit-form [name="'+name+'"]');if(await input.evaluate(el=>el.tagName==='SELECT'))await input.selectOption(String(value));else await input.fill(String(value));}
    const response=page.waitForResponse(r=>r.url().endsWith('/api/admin/'+resource)&&r.request().method()==='POST');await page.locator('#admin-edit-form button.primary').click();
    const saved=await response;assert.equal(saved.status(),201,'Real API create '+resource);await page.locator('#admin-edit-dialog').waitFor({state:'hidden'});return saved.json();
  }
  const origin=await create('locations',{name:'Origin '+suffix,province:'Test',address:'E2E A'});
  const destination=await create('locations',{name:'Destination '+suffix,province:'Test',address:'E2E B'});
  const operator=await create('operators',{name:'Operator '+suffix,address:'Test address',phone:'0901234567',email:'operator.'+suffix.toLowerCase()+'@example.com'});
  const route=await create('routes',{originId:origin.id,destinationId:destination.id,estimatedDurationMinutes:120});
  const vehicle=await create('vehicles',{operatorId:operator.id,licensePlate:'29A'+suffix,vehicleType:'BUS',seatCapacity:40});
  const date=new Date(Date.now()+30*86400000).toLocaleDateString('en-CA',{timeZone:'Asia/Ho_Chi_Minh'});
  const trip=await create('trips',{routeId:route.id,vehicleId:vehicle.id,departureTime:date+'T08:00',arrivalTime:date+'T10:00',price:150000});
  // Exercise update against the real API through the same generic form.
  await page.locator('[data-admin-view="locations"]').click();await page.locator('#admin-table tbody tr').filter({hasText:'Origin '+suffix}).getByRole('button',{name:'Chỉnh sửa'}).click();
  await page.locator('#admin-edit-form [name="address"]').fill('E2E updated address');await page.locator('#admin-edit-form button.primary').click();await page.locator('#admin-edit-dialog').waitFor({state:'hidden'});
  assert.equal((await request('/admin/locations?q='+encodeURIComponent('Origin '+suffix),null,adminToken)).body[0].address,'E2E updated address');
  await page.locator('#admin-logout').click();await page.waitForURL('**/?login=1');
  const email='passenger.'+suffix.toLowerCase()+'@example.com',password='Passenger2026!'+suffix;
  assert.equal((await request('/auth/register',{fullName:'E2E Passenger',email,password,phone:'0901234567'})).status,202);
  assert.equal((await request('/auth/verify-email',{email,code:await otp(email),password})).status,204);
  await login(email,password);await page.locator('#trips [data-book]').first().waitFor();
  const userToken=await page.evaluate(()=>sessionStorage.getItem('token'));
  assert.equal((await request('/admin/trips',null,userToken)).status,403);
  assert.equal((await request('/admin/users/1/role',{role:'ADMIN'},userToken,'PUT')).status,403);
  async function hold() {
    // The demo catalogue can fill many pages before the trip created by this test.
    await page.locator('nav [data-view="search"]').click();
    await page.locator('#origin').selectOption(String(origin.id));
    await page.locator('#destination').selectOption(String(destination.id));
    await page.locator('#departure-date').fill(date);
    await page.locator('#search-form .search-submit').click();
    await page.locator('#trips [data-book="' + trip.id + '"]').click();
    await page.locator('#quantity').fill('1');
    await page.getByRole('button', {name:'Giữ chỗ', exact:true}).click();
    await page.locator('#book-hold').waitFor({state:'visible'});
  }
  await hold();const first=(await request('/users/me/bookings?status=HELD&page=0&size=20',null,userToken)).body[0];assert.ok(first.id);
  const before=await page.locator('#hold-countdown').textContent();await page.locator('#book-close').click();await new Promise(r=>setTimeout(r,1200));await page.reload();await page.locator('#hold-list [data-hold]').waitFor();
  const restored=await request('/users/me/bookings?status=HELD&page=0&size=20',null,userToken);assert.equal(restored.body.length,1);assert.equal(restored.body[0].id,first.id);
  await page.locator('#hold-list [data-hold]').click();assert.ok(await page.locator('#hold-countdown').textContent() < before,'Countdown did not reset');await page.locator('#hold-confirm').click();await page.locator('#book-done').waitFor({state:'visible'});await page.locator('#book-close').click();
  await page.getByRole('button',{name:'Vé của tôi',exact:true}).click();await page.locator('#bookings [data-cancel="'+first.id+'"]').click();await page.waitForFunction(()=>document.querySelector('#bookings').textContent.includes('Đã huỷ'));
  assert.equal((await request('/bookings/'+first.id,null,userToken)).body.status,'CANCELLED');
  await hold();await page.locator('#hold-confirm').click();await page.locator('#book-done').waitFor({state:'visible'});await page.locator('#book-close').click();
  const confirmed=(await request('/users/me/bookings?status=CONFIRMED&page=0&size=20',null,userToken)).body[0];
  // Wait for the cookie logout to finish before login() navigates to a new document.
  const logout = page.waitForResponse(r => r.url() === new URL('/api/auth/logout', base).href && r.request().method() === 'POST');
  await page.locator('#logout').click();
  assert.equal((await logout).status(), 204);
  await page.waitForFunction(() => !sessionStorage.getItem('token'));
  await login(adminEmail,adminPassword);
  await page.waitForURL('**/admin.html');
  await page.locator('[data-admin-view="trips"]').click();await page.locator('#admin-table tbody tr').filter({hasText:'Origin '+suffix}).getByRole('button',{name:'Hủy chuyến'}).click();await page.locator('#admin-confirm-form button.primary').click();await page.locator('#admin-confirm-dialog').waitFor({state:'hidden'});
  await page.locator('[data-admin-view="bookings"]').click();await page.locator('#admin-filters [name="status"]').selectOption('REFUND_PENDING');await page.locator('#admin-filters button.primary').click();
  await page.locator('#admin-table tbody tr').filter({hasText:confirmed.bookingCode}).getByRole('button',{name:'Ghi nhận hoàn tiền'}).click();await page.locator('#admin-confirm-form button.primary').click();await page.locator('#admin-confirm-dialog').waitFor({state:'hidden'});
  const newAdminToken=await page.evaluate(()=>sessionStorage.getItem('token'));
  assert.equal((await request('/bookings/'+confirmed.id,null,newAdminToken)).body.status,'REFUNDED');
  const cancelled=(await request('/trips/'+trip.id)).body;assert.equal(cancelled.status,'CANCELLED');assert.equal(cancelled.availableSeats,40);
  assert.deepEqual(errors,[],'No console/script/API errors in the browser happy path');
});
