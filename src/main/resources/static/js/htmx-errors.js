// Shows why an htmx request failed. htmx leaves a 4xx/5xx response out of the page, so without
// this a refused action (posting into a month without a fiscal period, deleting a row that is no
// longer a draft) looks as if the button did nothing. The box is #htmx-error in layouts/main.html,
// a popover so that it stays above an open <dialog>.
(function () {
    const box = document.getElementById('htmx-error');
    const text = document.getElementById('htmx-error-message');
    const close = document.getElementById('htmx-error-close');
    if (!box || !text || !close) {
        throw new Error('htmx-errors.js: #htmx-error is missing from the layout');
    }

    function show(message) {
        text.textContent = message;
        // Re-open so that the box is the newest element of the top layer.
        if (box.matches(':popover-open')) {
            box.hidePopover();
        }
        box.showPopover();
    }

    function hide() {
        if (box.matches(':popover-open')) {
            box.hidePopover();
        }
    }

    function messageOf(xhr) {
        if (xhr.getResponseHeader('X-Password-Change-Required') !== null) {
            return 'Kata sandi harus diganti lebih dulu. Muat ulang halaman ini.';
        }
        if (xhr.getResponseHeader('X-Mfa-Required') !== null) {
            return 'Verifikasi dua langkah belum selesai. Muat ulang halaman ini.';
        }
        const type = xhr.getResponseHeader('Content-Type');
        if (type !== null && type.includes('application/json')) {
            try {
                const body = JSON.parse(xhr.responseText);
                if (typeof body.message === 'string' && body.message !== '') {
                    return body.message;
                }
            } catch (e) {
                console.error('htmx-errors.js: error response is not valid JSON', e);
            }
        }
        return 'Permintaan gagal (kode ' + xhr.status + ').';
    }

    document.addEventListener('htmx:responseError', function (event) {
        show(messageOf(event.detail.xhr));
    });
    document.addEventListener('htmx:sendError', function () {
        show('Server tidak dapat dihubungi. Periksa koneksi, lalu coba lagi.');
    });
    // A later action that succeeds makes the message stale.
    document.addEventListener('htmx:afterRequest', function (event) {
        if (event.detail.successful && event.detail.requestConfig.verb !== 'get') {
            hide();
        }
    });
    close.addEventListener('click', hide);
})();
