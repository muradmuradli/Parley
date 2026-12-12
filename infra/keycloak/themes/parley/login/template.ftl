<#import "field.ftl" as field>
<#import "footer.ftl" as loginFooter>
<#macro username>
  <#assign label>
    <#if !realm.loginWithEmailAllowed>${msg("username")}<#elseif !realm.registrationEmailAsUsername>${msg("usernameOrEmail")}<#else>${msg("email")}</#if>
  </#assign>
  <@field.group name="username" label=label>
    <div class="${properties.kcInputGroup}">
      <div class="${properties.kcInputGroupItemClass} ${properties.kcFill}">
        <span class="${properties.kcInputClass} ${properties.kcFormReadOnlyClass}">
          <input id="kc-attempted-username" value="${auth.attemptedUsername}" readonly>
        </span>
      </div>
      <div class="${properties.kcInputGroupItemClass}">
        <button id="reset-login" class="${properties.kcFormPasswordVisibilityButtonClass} kc-login-tooltip" type="button"
              aria-label="${msg('restartLoginTooltip')}" onclick="location.href='${url.loginRestartFlowUrl}'">
            <i class="fa-sync-alt fas" aria-hidden="true"></i>
            <span class="kc-tooltip-text">${msg("restartLoginTooltip")}</span>
        </button>
      </div>
    </div>
  </@field.group>
</#macro>

<#macro registrationLayout bodyClass="" displayInfo=false displayMessage=true displayRequiredFields=false>
<!DOCTYPE html>
<html class="${properties.kcHtmlClass!}"<#if realm.internationalizationEnabled> lang="${locale.currentLanguageTag}" dir="${(locale.rtl)?then('rtl','ltr')}"</#if>>

<head>
    <meta charset="utf-8">
    <meta http-equiv="Content-Type" content="text/html; charset=UTF-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1" />
    <meta name="robots" content="noindex, nofollow">
    <title>${msg("loginTitle",(realm.displayName!''))}</title>

    <link rel="preconnect" href="https://fonts.googleapis.com">
    <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
    <link href="https://fonts.googleapis.com/css2?family=DM+Sans:ital,wght@0,400;0,500;0,600;0,700;1,400&family=Instrument+Serif:ital@0;1&display=swap" rel="stylesheet">

    <#if properties.styles?has_content>
        <#list properties.styles?split(' ') as style>
            <link href="${url.resourcesPath}/${style}" rel="stylesheet" />
        </#list>
    </#if>
    <script type="importmap">
        {
            "imports": {
                "rfc4648": "${url.resourcesCommonPath}/vendor/rfc4648/rfc4648.js"
            }
        }
    </script>
    <#if scripts??>
        <#list scripts as script>
            <script src="${script}" type="text/javascript"></script>
        </#list>
    </#if>
    <script type="module" src="${url.resourcesPath}/js/passwordVisibility.js"></script>
    <script type="module">
        import { startSessionPolling } from "${url.resourcesPath}/js/authChecker.js";
        startSessionPolling("${url.ssoLoginInOtherTabsUrl?no_esc}");
    </script>
</head>

<body class="${properties.kcBodyClass!}">
<div class="${properties.kcLogin!}">
  <div class="${properties.kcLoginContainer!}">

    <section class="parley-brand-panel" aria-hidden="false">
      <a href="${url.loginUrl}" class="parley-brand">
        <svg viewBox="0 0 32 32" fill="none" class="parley-brand-mark" aria-hidden="true">
          <path d="M5 7.5A4.5 4.5 0 0 1 9.5 3h13A4.5 4.5 0 0 1 27 7.5v9a4.5 4.5 0 0 1-4.5 4.5H15l-6.75 5.25A1.5 1.5 0 0 1 5.85 25.3L5 21.5V7.5Z" fill="currentColor"/>
          <path d="M10 9.5h12M10 14h8" stroke="var(--pl-primary-foreground)" stroke-width="2" stroke-linecap="round"/>
        </svg>
        <span class="parley-brand-name">parley</span>
      </a>

      <div class="parley-brand-pitch">
        <p class="parley-brand-kicker">Just the two of you</p>
        <h2 class="parley-brand-headline">Less noise.<br/>More <em>conversation.</em></h2>
        <p class="parley-brand-copy">Direct messages with the people who matter. No feed, no groups, nothing competing for your attention.</p>
        <div class="parley-brand-rule"><span></span>Made for one-to-one</div>
      </div>

      <div class="parley-brand-sample">
        <div class="parley-sample-bubble">
          <div class="parley-sample-head">
            <span class="parley-sample-avatar">M</span>
            <span class="parley-sample-name">@mara</span>
            <span class="parley-sample-time">now</span>
          </div>
          <p class="parley-sample-text">Coffee first, then nowhere in particular?</p>
        </div>
      </div>
    </section>

    <section class="${properties.kcLoginMain!}">
      <div class="parley-mobile-brand">
        <a href="${url.loginUrl}" class="parley-brand">
          <svg viewBox="0 0 32 32" fill="none" class="parley-brand-mark" aria-hidden="true">
            <path d="M5 7.5A4.5 4.5 0 0 1 9.5 3h13A4.5 4.5 0 0 1 27 7.5v9a4.5 4.5 0 0 1-4.5 4.5H15l-6.75 5.25A1.5 1.5 0 0 1 5.85 25.3L5 21.5V7.5Z" fill="currentColor"/>
            <path d="M10 9.5h12M10 14h8" stroke="var(--pl-primary-foreground)" stroke-width="2" stroke-linecap="round"/>
          </svg>
          <span class="parley-brand-name">parley</span>
        </a>
      </div>

      <div class="parley-form-wrap">
        <div class="${properties.kcLoginMainBody!}">

          <#if !(auth?has_content && auth.showUsername() && !auth.showResetCredentials())>
            <div id="kc-page-title" class="parley-page-title"><#nested "header"></div>
          <#else>
            <div id="kc-page-title" class="parley-page-title"><#nested "show-username"><@username /></div>
          </#if>

          <#if displayRequiredFields>
            <p class="parley-required-legend"><span class="${properties.kcInputRequiredClass!}">&#42;</span> ${msg("requiredFields")}</p>
          </#if>

          <#if displayMessage && message?has_content && (message.type != 'warning' || !isAppInitiatedAction??)>
            <div class="${properties.kcAlertClass!} parley-alert-${message.type}" role="alert">
              ${kcSanitize(message.summary)?no_esc}
            </div>
          </#if>

          <#nested "form">

          <#if auth?has_content && auth.showTryAnotherWayLink()>
            <form id="kc-select-try-another-way-form" action="${url.loginAction}" method="post" novalidate="novalidate">
                <input type="hidden" name="tryAnotherWay" value="on"/>
                <a id="try-another-way" href="javascript:document.forms['kc-select-try-another-way-form'].requestSubmit()"
                    class="${properties.kcButtonSecondaryClass} ${properties.kcButtonBlockClass}">
                      ${kcSanitize(msg("doTryAnotherWay"))?no_esc}
                </a>
            </form>
          </#if>

          <#if displayInfo>
            <div id="kc-info" class="${properties.kcSignUpClass!}">
              <div id="kc-info-wrapper" class="${properties.kcInfoAreaWrapperClass!}">
                  <#nested "info">
              </div>
            </div>
          </#if>

          <#nested "socialProviders">
        </div>
        <p class="parley-footer-tagline">A quiet place to talk, one person at a time.</p>
      </div>
    </section>

    <@loginFooter.content/>
  </div>
</div>
</body>
</html>
</#macro>
