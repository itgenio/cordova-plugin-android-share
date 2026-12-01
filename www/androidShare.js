var exec = require('cordova/exec');

function readFile(file) {
  return new Promise(function (resolve, reject) {
    var reader = new FileReader();

    reader.onload = function () {
      var dataUrl = reader.result;
      resolve({ name: file.name, type: file.type, data: dataUrl.slice(dataUrl.indexOf(',') + 1) });
    };

    reader.onerror = function () {
      reject(reader.error);
    };

    reader.readAsDataURL(file);
  });
}

exports.share = function (data) {
  var shareData = data || {};

  return Promise.resolve()
    .then(function () {
      return Promise.all(Array.from(shareData.files || []).map(readFile));
    })
    .then(function (files) {
      return new Promise(function (resolve, reject) {
        var onSuccess = function () {
          resolve();
        };

        var onError = function (message) {
          reject(new Error(message));
        };

        exec(onSuccess, onError, 'AndroidShare', 'share', [
          { title: shareData.title, text: shareData.text, url: shareData.url, files: files },
        ]);
      });
    });
};
