<#assign codice = call.getPropertyValueById("jconon_call:codice")!''>
<#assign scadenza = call.getPropertyValueById("jconon_call:data_fine_invio_domande_index").time?datetime?string("dd MMMM yyyy 'alle' HH:mm")>
<#assign link = frontendUrl?? && frontendUrl?has_content>
<html>
<head><meta http-equiv="Content-Type" content="text/html; charset=UTF-8"></head>
<body style="margin:0;padding:0;background:#f5f7fa;">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background:#f5f7fa;">
<tr><td align="center" style="padding:24px 12px;">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:640px;background:#ffffff;border:1px solid #e3e8ee;border-radius:6px;font-family:Arial,Helvetica,sans-serif;font-size:15px;line-height:1.6;color:#17324d;">
<tr><td style="padding:24px 28px 8px;">
<p style="margin:0 0 14px;">${message('mail.reminder.application.1')} ${folder.getPropertyValueById("jconon_application:nome")} ${folder.getPropertyValueById("jconon_application:cognome")},</p>
<p style="margin:0 0 14px;">${message('mail.reminder.application.2')}
<#if link><a href="${frontendUrl}/call-detail?callId=${callId}" style="color:#0066cc;font-weight:bold;">${codice}</a><#else><strong>${codice}</strong></#if>
${message('mail.reminder.application.2.bis')}</p>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="margin:0 0 16px;">
<tr><td style="border-left:4px solid #0066cc;background:#f0f6fc;padding:12px 16px;">
<strong>${message('mail.reminder.application.3', scadenza)}</strong><br>
<span style="font-size:13px;color:#455b71;">${message('mail.reminder.application.3.bis')}</span>
</td></tr>
</table>
<p style="margin:0 0 6px;">${message('mail.reminder.application.steps')}</p>
<ol style="margin:0 0 18px;padding-left:22px;">
<li>${message('mail.reminder.application.step.1')}</li>
<li>${message('mail.reminder.application.step.2')}</li>
<li>${message('mail.reminder.application.step.3')}</li>
</ol>
<#if link>
<table role="presentation" cellpadding="0" cellspacing="0" style="margin:0 0 18px;">
<tr><td style="background:#0066cc;border-radius:4px;">
<a href="${frontendUrl}/manage-application?callId=${callId}" style="display:inline-block;padding:11px 22px;color:#ffffff;text-decoration:none;font-weight:bold;">${message('mail.reminder.application.button')}</a>
</td></tr>
</table>
<p style="margin:0 0 14px;font-size:13px;color:#455b71;">${message('mail.reminder.application.links')}
<a href="${frontendUrl}/call-detail?callId=${callId}" style="color:#0066cc;">${message('mail.reminder.application.link.call')}</a> &middot;
<a href="${frontendUrl}/my-applications" style="color:#0066cc;">${message('mail.reminder.application.link.applications')}</a> &middot;
<a href="${frontendUrl}/helpdesk" style="color:#0066cc;">${message('mail.reminder.application.link.helpdesk')}</a></p>
<#else>
<p style="margin:0 0 14px;">${message('mail.reminder.application.4')}</p>
</#if>
<p style="margin:0 0 14px;">${message('mail.reminder.application.6')}</p>
</td></tr>
<tr><td style="padding:12px 28px 20px;border-top:1px solid #e3e8ee;font-size:12px;color:#5c6f82;">
${message('mail.reminder.application.5')}<br>
${message('mail.append.helpdesk.4')} ${message('mail.append.helpdesk.5')}
</td></tr>
</table>
</td></tr>
</table>
</body>
</html>
