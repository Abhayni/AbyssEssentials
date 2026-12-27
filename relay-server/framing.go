package main

import (
	"encoding/binary"
	"errors"
	"io"
)

const (
	FrameOpen  byte = 0x01
	FrameData  byte = 0x02
	FrameClose byte = 0x03
	FramePing  byte = 0x04
	FramePong  byte = 0x05
	FrameKick  byte = 0x06

	HeaderSize   = 9
	MaxFrameSize = 32 * 1024 // 32 KiB per frame cap
)

var (
	ErrFrameTooLarge = errors.New("mux frame exceeds maximum size")
	ErrFrameType     = errors.New("unknown mux frame type")
)

type Frame struct {
	Type     byte
	StreamID uint32
	Payload  []byte
}

func WriteFrame(w io.Writer, f Frame) error {
	if len(f.Payload) > MaxFrameSize {
		return ErrFrameTooLarge
	}
	var header [HeaderSize]byte
	header[0] = f.Type
	binary.BigEndian.PutUint32(header[1:5], f.StreamID)
	binary.BigEndian.PutUint32(header[5:9], uint32(len(f.Payload)))
	if _, err := w.Write(header[:]); err != nil {
		return err
	}
	if len(f.Payload) > 0 {
		_, err := w.Write(f.Payload)
		return err
	}
	return nil
}

func ReadFrame(r io.Reader) (Frame, error) {
	var header [HeaderSize]byte
	if _, err := io.ReadFull(r, header[:]); err != nil {
		return Frame{}, err
	}
	ftype := header[0]
	if ftype < FrameOpen || ftype > FrameKick {
		return Frame{}, ErrFrameType
	}
	streamID := binary.BigEndian.Uint32(header[1:5])
	length := binary.BigEndian.Uint32(header[5:9])
	if length > MaxFrameSize {
		return Frame{}, ErrFrameTooLarge
	}
	var payload []byte
	if length > 0 {
		payload = make([]byte, length)
		if _, err := io.ReadFull(r, payload); err != nil {
			return Frame{}, err
		}
	}
	return Frame{Type: ftype, StreamID: streamID, Payload: payload}, nil
}
