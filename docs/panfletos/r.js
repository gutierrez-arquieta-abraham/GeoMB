const {chromium}=require('playwright');(async()=>{const b=await chromium.launch();const p=await b.newPage({viewport:{width:1080,height:1350},deviceScaleFactor:1});
await p.goto('file://'+process.cwd()+'/p.html');await p.waitForTimeout(500);
for(const i of [1,2,3,4,5]){await p.locator('#s'+i).screenshot({path:'GeoMB_novedades_'+i+'.png'});}await b.close();})();
