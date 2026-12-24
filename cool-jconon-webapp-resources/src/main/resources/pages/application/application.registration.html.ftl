<#assign codice = call.getPropertyValue("jconon_call:codice")!''>
<#assign descrizione = call.getPropertyValue("jconon_call:descrizione")!''>
<#assign sede = call.getPropertyValue("jconon_call:sede")!''>
<#assign link = contextURL?? && contextURL?has_content>
<#assign scadenzaCal = call.getPropertyValue("jconon_call:data_fine_invio_domande_index")!''>
<#assign invioCal = folder.getPropertyValue("jconon_application:data_domanda")!''>
<html>
<head><meta http-equiv="Content-Type" content="text/html; charset=UTF-8"></head>
<body style="margin:0;padding:0;background:#f5f7fa;">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background:#f5f7fa;">
<tr><td align="center" style="padding:24px 12px;">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:640px;background:#ffffff;border:1px solid #e3e8ee;border-radius:6px;font-family:Arial,Helvetica,sans-serif;font-size:15px;line-height:1.6;color:#17324d;">
<tr><td style="padding:24px 28px 8px;">
<p style="margin:0 0 14px;">${message('mail.confirm.application.1')} ${folder.getPropertyValue("jconon_application:nome")} ${folder.getPropertyValue("jconon_application:cognome")},</p>
<p style="margin:0 0 14px;">${message('mail.confirm.application.2')}
<#if link><a href="${contextURL}/call-detail?callId=${call.getId()}" style="color:#0066cc;font-weight:bold;">${codice}</a><#else><strong>${codice}</strong></#if>
${message('mail.confirm.application.2.bis')}</p>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="margin:0 0 16px;">
<tr><td style="border-left:4px solid #c9d3dd;background:#f5f7fa;padding:12px 16px;font-size:14px;">
${descrizione}<#if sede?has_content><br><span style="color:#455b71;">${sede}</span></#if>
</td></tr>
</table>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="margin:0 0 16px;">
<tr><td style="border-left:4px solid #008055;background:#e9f6f0;padding:12px 16px;">
<strong><#if invioCal?has_content>${message('mail.confirm.application.sent', invioCal.time?datetime?string("dd MMMM yyyy 'alle' HH:mm"))}<#else>${message('mail.confirm.application.sent.nodate')}</#if></strong><br>
<span style="font-size:13px;color:#24543f;">${message('mail.confirm.application.sent.bis')}</span>
</td></tr>
</table>
<p style="margin:0 0 14px;"><#if scadenzaCal?has_content>${message('mail.confirm.application.4', scadenzaCal.time?datetime?string("dd MMMM yyyy 'alle' HH:mm"))}<#else>${message('mail.confirm.application.4.bis')}</#if></p>
<#if link>
<table role="presentation" cellpadding="0" cellspacing="0" style="margin:0 0 18px;">
<tr><td style="background:#0066cc;border-radius:4px;">
<a href="${contextURL}/my-applications" style="display:inline-block;padding:11px 22px;color:#ffffff;text-decoration:none;font-weight:bold;">${message('mail.confirm.application.button')}</a>
</td></tr>
</table>
<p style="margin:0 0 14px;font-size:13px;color:#455b71;">${message('mail.reminder.application.links')}
<a href="${contextURL}/call-detail?callId=${call.getId()}" style="color:#0066cc;">${message('mail.reminder.application.link.call')}</a> &middot;
<a href="${contextURL}/helpdesk" style="color:#0066cc;">${message('mail.reminder.application.link.helpdesk')}</a></p>
</#if>
<p style="margin:0 0 14px;">${message('mail.confirm.application.5')}</p>
</td></tr>
<tr><td style="padding:12px 28px 20px;border-top:1px solid #e3e8ee;font-size:12px;color:#5c6f82;">
${message('mail.append.helpdesk.4')} ${message('mail.append.helpdesk.5')}
</td></tr>
</table>
</td></tr>
</table>
</body>
</html>
