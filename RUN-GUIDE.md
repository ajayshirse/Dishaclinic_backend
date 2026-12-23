# DISHA – चालवण्याची पद्धत

## 1. Backend (Java 21 + MySQL)
1. MySQL सुरू करा आणि `disha_clinic_db` database तयार ठेवा. DB user/password `.env` मध्ये तपासा.
2. `disha-clinic-backend` folder मध्ये: `mvnw.cmd spring-boot:run` (Linux/Mac: `./mvnw spring-boot:run`). Port 9094.
3. हा database आधी वापरलेला असेल तरच: backup घेऊन `sql-old-service-slugs.sql` एकदा चालवा.

## 2. Admin CMS आणि Website (दोन वेगळ्या terminal मध्ये)
    cd DISHA-CMS-ADMIN            &&  python -m http.server 5500
    cd dishaclinic/public_html    &&  python -m http.server 8080
Admin: http://localhost:5500   Website: http://localhost:8080
(VS Code Live Server सुद्धा चालेल. file:// ने double-click करून उघडू नका.)

## 3. तपासणी
1. Admin मध्ये login करा.
2. Services आणि Blog Management एकदा उघडा (पहिल्यांदा content database मध्ये भरतो).
3. काहीतरी बदला -> Publish -> website refresh करा.
   Website Settings (header/footer) दुसऱ्या refresh ला दिसतात.

## Live server वर
- Website: `public_html/assets/js/config.js` मधील `DISHACMS_API_BASE` ओळ uncomment करा.
- Admin: `assets/js/config.js` मध्ये `window.DISHA_API_BASE` द्या.
- Backend: `CORS_ALLOWED_ORIGINS` मध्ये website आणि admin चे domain, `COOKIE_SECURE=true`, आणि HTTPS वापरा.
- `.env` कधीही public folder किंवा Git मध्ये टाकू नका.

## मर्यादा
- Published बदल JavaScript ने page load झाल्यावर लागतात (क्षणभर जुना text दिसू शकतो; काही search engines जुनाच HTML वाचू शकतात). Meta title/description/JSON-LD बदलत नाहीत.
- Admin मधून नवीन add केलेली service/blog `services/view/?slug=...` / `blogs/view/?slug=...` वर उघडते (noindex).
- SEO Management, Dashboard counts आणि Doctors साठी backend अजून नाही.
- जुने `services/fissure-treatment/` सारखे folders तसेच आहेत; live वर नवीन URL कडे 301 redirect लावा.
