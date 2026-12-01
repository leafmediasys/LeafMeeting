export class BrowserMeetingRecorder {
    constructor(videoGrid) {
        this.videoGrid = videoGrid;
        this.mediaRecorder = null;
        this.chunks = [];
        this.canvas = null;
        this.canvasStream = null;
        this.animationFrame = null;
        this.audioContext = null;
        this.audioDestination = null;
        this.connectedAudioTracks = new Set();
        this.recordingBlob = null;
        this.stopPromise = null;
    }

    start(localStream) {
        if (this.mediaRecorder && this.mediaRecorder.state !== 'inactive') {
            throw new Error('A recording is already active.');
        }
        if (!window.MediaRecorder || !HTMLCanvasElement.prototype.captureStream) {
            throw new Error('This browser does not support meeting recording.');
        }

        this.canvas = document.createElement('canvas');
        this.canvas.width = 1280;
        this.canvas.height = 720;
        const context = this.canvas.getContext('2d');
        if (!context) {
            throw new Error('Could not initialize the recording canvas.');
        }

        this.canvasStream = this.canvas.captureStream(15);
        const audioTracks = [];
        this.audioContext = new AudioContext();
        this.audioDestination = this.audioContext.createMediaStreamDestination();
        this._connectAudioTracks(localStream);
        const audioStream = this.audioDestination.stream;
        audioTracks.push(...audioStream.getAudioTracks());

        const recordingStream = new MediaStream([
            ...this.canvasStream.getVideoTracks(),
            ...audioTracks
        ]);
        if (recordingStream.getTracks().length === 0) {
            throw new Error('No audio or video is available to record.');
        }

        const mimeType = ['video/webm;codecs=vp8,opus', 'video/webm']
            .find(type => MediaRecorder.isTypeSupported(type));
        this.mediaRecorder = mimeType
            ? new MediaRecorder(recordingStream, { mimeType })
            : new MediaRecorder(recordingStream);
        this.chunks = [];
        this.recordingBlob = null;
        this.stopPromise = null;
        this.mediaRecorder.ondataavailable = event => {
            if (event.data && event.data.size > 0) {
                this.chunks.push(event.data);
            }
        };
        this.mediaRecorder.onstop = () => {
            this.recordingBlob = new Blob(this.chunks, {
                type: this.mediaRecorder.mimeType || 'video/webm'
            });
        };
        this.mediaRecorder.start(1000);

        const drawFrame = () => {
            context.fillStyle = '#111827';
            context.fillRect(0, 0, this.canvas.width, this.canvas.height);
            this._connectAudioTracks(localStream);

            const videos = [
                ...Array.from(this.videoGrid.tiles.values(), tile => tile.videoEl),
                ...(this.videoGrid.activeScreenPeerId ? [this.videoGrid.screenVideo] : [])
            ].filter(video => video.readyState >= HTMLMediaElement.HAVE_CURRENT_DATA
                && video.videoWidth > 0 && video.videoHeight > 0);

            if (videos.length > 0) {
                const columns = Math.ceil(Math.sqrt(videos.length));
                const rows = Math.ceil(videos.length / columns);
                const cellWidth = this.canvas.width / columns;
                const cellHeight = this.canvas.height / rows;
                videos.forEach((video, index) => {
                    const x = (index % columns) * cellWidth;
                    const y = Math.floor(index / columns) * cellHeight;
                    const scale = Math.min(cellWidth / video.videoWidth, cellHeight / video.videoHeight);
                    const width = video.videoWidth * scale;
                    const height = video.videoHeight * scale;
                    context.drawImage(video, x + (cellWidth - width) / 2, y + (cellHeight - height) / 2, width, height);
                });
            }
            this.animationFrame = requestAnimationFrame(drawFrame);
        };
        drawFrame();
    }

    _connectAudioTracks(localStream) {
        const streams = [
            localStream,
            ...Array.from(this.videoGrid.tiles.values(), tile => tile.videoEl.srcObject),
            ...Array.from(this.videoGrid.screenStreams.values(), screen => screen.stream)
        ].filter(Boolean);

        streams.flatMap(stream => stream.getAudioTracks()).forEach(track => {
            if (track.readyState !== 'live' || this.connectedAudioTracks.has(track.id)) {
                return;
            }
            const source = this.audioContext.createMediaStreamSource(new MediaStream([track]));
            source.connect(this.audioDestination);
            this.connectedAudioTracks.add(track.id);
        });
    }

    stop() {
        if (this.recordingBlob) {
            return Promise.resolve(this.recordingBlob);
        }
        if (!this.mediaRecorder || this.mediaRecorder.state === 'inactive') {
            return Promise.reject(new Error('There is no active recording.'));
        }
        if (!this.stopPromise) {
            this.stopPromise = new Promise((resolve, reject) => {
                this.mediaRecorder.addEventListener('stop', () => {
                    this._releaseResources();
                    if (!this.recordingBlob || this.recordingBlob.size === 0) {
                        reject(new Error('The recording did not contain any media.'));
                    } else {
                        resolve(this.recordingBlob);
                    }
                }, { once: true });
                this.mediaRecorder.addEventListener('error', event => {
                    this._releaseResources();
                    reject(event.error || new Error('Could not finalize the recording.'));
                }, { once: true });
                this.mediaRecorder.stop();
            });
        }
        return this.stopPromise;
    }

    async discard() {
        if (this.mediaRecorder && this.mediaRecorder.state !== 'inactive') {
            try {
                await this.stop();
            } catch {
                // Discarding an incomplete recording does not need to expose its blob.
            }
        }
        this.chunks = [];
        this.recordingBlob = null;
        this._releaseResources();
    }

    _releaseResources() {
        if (this.animationFrame !== null) {
            cancelAnimationFrame(this.animationFrame);
            this.animationFrame = null;
        }
        if (this.canvasStream) {
            this.canvasStream.getTracks().forEach(track => track.stop());
            this.canvasStream = null;
        }
        if (this.canvas) {
            this.canvas = null;
        }
        if (this.audioContext && this.audioContext.state !== 'closed') {
            this.audioContext.close();
        }
        this.audioContext = null;
        this.audioDestination = null;
        this.connectedAudioTracks.clear();
    }
}
