/* Tutorial films on documentation pages (scripts/mkdocs_videos.py): a chapter link jumps to its place
 * in the player. Without this script the link opens the film itself at that place. */
document.addEventListener("click", function (event) {
  var link = event.target.closest ? event.target.closest(".fxt-video a[data-t]") : null;
  if (!link || event.ctrlKey || event.metaKey || event.shiftKey) {
    return;
  }
  event.preventDefault();
  var player = link.closest(".fxt-video").querySelector("video");
  var seconds = Number(link.dataset.t);
  function seek() {
    player.currentTime = seconds;
  }
  if (player.readyState >= 1) {
    seek();
  } else {
    player.addEventListener("loadedmetadata", seek, { once: true });
  }
  var started = player.play();
  if (started && started.catch) {
    started.catch(function () { /* the reader presses play */ });
  }
});
